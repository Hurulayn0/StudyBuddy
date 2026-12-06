"""Real teacher UI -> FCM -> student SystemUI tests. No Firebase writes or mock sender.
Run through Run-TwoDeviceTests.ps1. Credentials come only from environment.
"""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import time
from uuid import UUID, uuid4
import warnings
import xml.etree.ElementTree as ET

import pytest
from selenium.common.exceptions import NoSuchElementException, StaleElementReferenceException, WebDriverException
from appium import webdriver
from appium.options.android import UiAutomator2Options
from appium.webdriver.common.appiumby import AppiumBy

ROOT = Path(__file__).resolve().parents[2]
PKG = 'com.studybuddy.app'
SDK = Path(os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT')
           or Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk')
ADB = str(SDK / 'platform-tools/adb.exe')
OUT = Path(os.environ.get('STUDYBUDDY_E2E_OUTPUT')
           or ROOT / 'verification' / ('e2e-' + time.strftime('%Y%m%d-%H%M%S')))
OUT.mkdir(parents=True, exist_ok=True)
SYSTEM_UI_ROW = "./ancestor::*[@resource-id='com.android.systemui:id/expandableNotificationRow'][1]"
PUSH_TAG = re.compile(r'pkg=com\.studybuddy\.app\b[^\r\n]*\btag=teacher_announcements:([\w-]+):([\w-]+)\s')
FCM_RECEIVED = re.compile(r'received messageId=((?!null\s)\S+) announcementId=([\w-]+)\s')
PENDING_NOTIFICATION_TITLE = 'New teacher announcement'


def wait(fn, timeout=60, description='condition'):
    end = time.monotonic() + timeout
    last = None
    while time.monotonic() < end:
        try:
            result = fn()
            if result:
                return result
        except (NoSuchElementException, StaleElementReferenceException) as exc:
            last = type(exc).__name__
        except WebDriverException as exc:
            raise AssertionError('Android automation connection failed: ' + str(exc).split('Stacktrace:')[0][:1200]) from exc
        time.sleep(1)
    raise AssertionError(f'Timed out waiting for {description}; last error: {last}')


def capture_screen(serial, path):
    screenshot = subprocess.check_output(
        [ADB, '-s', serial, 'exec-out', 'screencap', '-p'], timeout=15,
    )
    if screenshot.startswith(b'\x89PNG\r\n\x1a\n'):
        path.write_bytes(screenshot)


class Device:
    def __init__(self, serial, port, role):
        self.serial, self.role = serial, role
        self.logged_in = False
        print(f'Connecting {role}: {serial}', flush=True)
        self.adb('shell', 'input', 'keyevent', 'KEYCODE_WAKEUP')
        self.adb('shell', 'wm', 'dismiss-keyguard')
        opts = UiAutomator2Options().load_capabilities({
            'platformName': 'Android', 'appium:automationName': 'UiAutomator2',
            'appium:udid': serial, 'appium:systemPort': port,
            'appium:noReset': True, 'appium:newCommandTimeout': 300,
            'appium:uiautomator2ServerInstallTimeout': 120000,
            'appium:uiautomator2ServerLaunchTimeout': 120000,
            'appium:adbExecTimeout': 120000,
            # These UI and SystemUI flows only need UiAutomator2 instrumentation.
            'appium:skipDeviceInitialization': True,
        })
        self.driver = webdriver.Remote(os.environ.get('APPIUM_URL', 'http://127.0.0.1:4723'), options=opts)
        self.driver.update_settings({'waitForIdleTimeout': 100, 'waitForSelectorTimeout': 0, 'enforceXPath1': True, 'limitXPathContextScope': False})

    def adb(self, *args):
        return subprocess.check_output([ADB, '-s', self.serial, *args], timeout=60, encoding='utf-8')

    def nodes(self, text):
        literal = json.dumps(text, ensure_ascii=False)
        found = self.driver.find_elements(AppiumBy.XPATH, '//*[@text=' + literal + ']')
        if not found and self.driver.find_elements(AppiumBy.ID, 'android:id/aerr_wait'):
            raise AssertionError('Android system is not responding. Close unused programs and cold boot the emulators; this is not a successful notification test.')
        return found

    def swipe(self, down=False):
        size = self.driver.get_window_size()
        self.driver.execute_script('mobile: swipeGesture', {
            'left': size['width'] // 4, 'width': size['width'] // 2,
            'top': int(size['height'] * .25), 'height': int(size['height'] * .55),
            'direction': 'down' if down else 'up', 'percent': .85,
        })

    def text(self, text, scroll=False, timeout=45):
        def find():
            found = [n for n in self.nodes(text) if n.is_displayed()]
            if found:
                return found[-1]
            if scroll:
                self.swipe()
            return None
        return wait(find, timeout, text)

    def click(self, text, scroll=False):
        element = self.text(text, scroll)
        self.driver.execute_script('mobile: clickGesture', {'elementId': element.id})

    def shot(self, name):
        name = name.replace(':', '-')
        try:
            self.driver.save_screenshot(str(OUT / f'{name}-{self.role}.png'))
            (OUT / f'{name}-{self.role}.xml').write_text(self.driver.page_source, encoding='utf-8')
        except WebDriverException as exc:
            # Preserve the original failure if Android itself or UiAutomator died.
            (OUT / f'{name}-{self.role}-capture-error.txt').write_text(str(exc), encoding='utf-8')
            try:
                capture_screen(self.serial, OUT / f'{name}-{self.role}.png')
            except subprocess.SubprocessError:
                pass
            if 'failure' not in name:
                raise

    def main(self):
        self.adb('shell', 'cmd', 'statusbar', 'collapse')
        self.adb('shell', 'am', 'start', '-W', '-n', PKG+'/.MainActivity')

    def hide_keyboard(self):
        # Gboard may first dismiss its clipboard panel and only then the keyboard.
        for _ in range(3):
            if not self.driver.is_keyboard_shown():
                return
            self.driver.hide_keyboard()
            time.sleep(.4)
        assert not self.driver.is_keyboard_shown(), 'Keyboard did not close'

    def form_field(self, label):
        if label in ('Email', 'Password'):
            flag = 'true' if label == 'Password' else 'false'
            selector = "//android.widget.EditText[@password='" + flag + "']"
        else:
            selector = '//android.widget.EditText[.//*[@text=' + json.dumps(label) + ']]'
        return wait(lambda: self.driver.find_elements(AppiumBy.XPATH, selector), 12, label + ' field')[0]

    def fill_field(self, label, value, secret=False):
        # Compose can replace its accessibility nodes when the preceding field
        # changes. Always reacquire, focus, type, then verify the new node.
        for attempt in range(3):
            self.hide_keyboard()
            field = self.form_field(label)
            self.driver.execute_script('mobile: clickGesture', {'elementId': field.id})
            field = self.form_field(label)
            field.clear()
            field.send_keys(value)
            deadline = time.monotonic() + 5
            while time.monotonic() < deadline:
                actual = self.form_field(label).get_attribute('text') or ''
                valid = len(actual) == len(value) if secret else actual == value
                if valid:
                    return
                time.sleep(.3)
            print(f'{self.role}: retrying input in {label}', flush=True)
        raise AssertionError(f'{self.role}: {label} was not filled; sign-in was not attempted')

    def login(self, email, password):
        self.main()
        # A cold-boot system ANR may leave a modal over the app. Allow the
        # system to recover once during setup; never hide ANRs during a test.
        pending = self.driver.find_elements(AppiumBy.ID, 'android:id/aerr_wait')
        if pending:
            print(f'{self.role}: waiting for Android system recovery', flush=True)
            self.driver.execute_script('mobile: clickGesture', {'elementId': pending[0].id})
            time.sleep(3)
        wait(lambda: self.nodes('Sign out') or self.nodes('Student sign-in'), 90, 'login or home')
        if self.nodes('Sign out'):
            self.click('Sign out')
            # An overloaded emulator can miss a tap. Retry once only if the
            # same sign-out control remains and login has not appeared.
            until = time.monotonic() + 8
            while time.monotonic() < until and not self.nodes('Student sign-in'):
                time.sleep(.5)
            if not self.nodes('Student sign-in') and self.nodes('Sign out'):
                print(f'{self.role}: retrying sign-out tap', flush=True)
                self.click('Sign out')
        print(f'{self.role}: waiting for login form', flush=True)
        self.text('Student sign-in')
        try:
            self.fill_field('Email', email)
            self.fill_field('Password', password, secret=True)
        except WebDriverException:
            raise AssertionError(f'{self.role}: Android automation failed while entering credentials') from None
        self.hide_keyboard()
        if self.form_field('Email').get_attribute('text') != email:
            raise AssertionError('Email input was lost')
        password_size = len(password)
        entered_size = len(self.form_field('Password').get_attribute('text') or '')
        assert entered_size == password_size, 'Password input was lost'
        button = 'Teacher sign-in' if self.role == 'teacher' else 'Student sign-in'
        assert self.text(button).is_enabled(), 'Sign-in button is disabled after verified input'
        self.click(button)

        def signed_in():
            if self.nodes('Sign-in failed. Check your email, password, and connection.'):
                raise AssertionError(f'{self.role}: Firebase sign-in failed in the app')
            if self.nodes('This account does not match the selected sign-in type.'):
                raise AssertionError(f'{self.role}: the signed-in account has the wrong role')
            home_heading = 'Teacher Home' if self.role == 'teacher' else 'Hello, ' + email.split('@', 1)[0] + '!'
            return self.nodes('Sign out') and self.nodes(home_heading)

        wait(signed_in, 60, f'{self.role} Firebase sign-in')
        self.logged_in = True
        print(f'{self.role}: login complete', flush=True)
        try:
            self.adb('shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS')
        except subprocess.CalledProcessError:
            pass


@pytest.fixture(scope='module')
def devices():
    password = os.environ.get('STUDYBUDDY_TEST_PASSWORD')
    assert password, 'Set STUDYBUDDY_TEST_PASSWORD before running'
    teacher_serial = os.environ['TEACHER_SERIAL']
    student_serial = os.environ['STUDENT_SERIAL']
    assert teacher_serial != student_serial, 'Teacher and student must use distinct Android devices'
    teacher = student = None
    try:
        teacher = Device(teacher_serial, 8201, 'teacher')
        student = Device(student_serial, 8202, 'student')
        teacher.login(os.environ.get('TEACHER_EMAIL', 'teacher@test.com'), password)
        teacher.shot('00-login')
        student.login(os.environ.get('STUDENT_EMAIL', 'student2@test.com'), password)
        student.shot('00-login')
        yield teacher, student
    except Exception:
        # The password field may be showing the last typed character. Clear the
        # whole login screen before taking diagnostics from unsigned-in devices.
        for role, serial, device in (('teacher', teacher_serial, teacher), ('student', student_serial, student)):
            try:
                if device is None:
                    capture_screen(serial, OUT / f'setup-failure-{role}.png')
                    continue
                if not device.logged_in:
                    device.adb('shell', 'am', 'force-stop', PKG)
                    device.main()
                device.shot('setup-failure')
            except (subprocess.SubprocessError, WebDriverException):
                pass
        raise
    finally:
        for device in (teacher, student):
            if device:
                try:
                    device.driver.quit()
                except WebDriverException as exc:
                    warnings.warn('Android automation cleanup failed: ' + str(exc).split('Stacktrace:')[0][:300])


def send(teacher, student, title, body, lesson):
    print(f'Teacher: creating {title}', flush=True)
    student.main()
    student.adb('shell', 'input', 'keyevent', 'KEYCODE_HOME')
    teacher.main()
    teacher.click('Home')
    if teacher.nodes('Close composer'):
        teacher.click('Close composer')
    teacher.click('Create Announcement')
    teacher.text('New announcement')
    fields = teacher.driver.find_elements(AppiumBy.CLASS_NAME, 'android.widget.EditText')
    assert len(fields) >= 2
    fields[0].send_keys(title)
    fields[1].send_keys(body)
    teacher.hide_keyboard()
    link_button = 'Link a lesson, assignment or exam'
    teacher.click(link_button, scroll=True)
    try:
        teacher.text('No linked record', timeout=6)
    except AssertionError:
        teacher.click(link_button)
        teacher.text('No linked record', timeout=10)
    teacher.click('Lesson: ' + lesson)
    print('Teacher: linked lesson ' + lesson, flush=True)
    teacher.text('Search by name or email', scroll=True)
    search = teacher.driver.find_element(AppiumBy.XPATH, "//android.widget.EditText[.//*[@text='Search by name or email']]")
    email = os.environ.get('STUDENT_EMAIL', 'student2@test.com')
    search.send_keys(email)
    teacher.hide_keyboard()
    teacher.click('Deselect All', scroll=True)
    email_bounds = teacher.text(email, scroll=True, timeout=30).rect
    email_y = email_bounds['y'] + email_bounds['height'] / 2
    boxes = []
    for candidate in teacher.driver.find_elements(AppiumBy.CLASS_NAME, 'android.widget.CheckBox'):
        bounds = candidate.rect
        if candidate.is_displayed() and bounds['y'] <= email_y <= bounds['y'] + bounds['height']:
            boxes.append(candidate)
    assert len(boxes) == 1, 'Exactly one filtered student must be visible'
    box = boxes[0]
    assert box.get_attribute('checked') == 'false', 'The student checkbox must be cleared before selecting'
    teacher.driver.execute_script('mobile: clickGesture', {'elementId': box.id})
    wait(lambda: box.get_attribute('checked') == 'true', 8, 'the selected student checkbox')
    teacher.shot(title+'-selected')
    previous_inbox_ids = set(fcm_messages(student))
    print('Teacher: sending announcement', flush=True)
    teacher.click('Send Now', scroll=True)
    teacher.text('Student replies', timeout=90)
    return previous_inbox_ids


def fcm_messages(student):
    log = student.adb('logcat', '-d', '-s', 'StudyBuddyFCM:I')
    return {inbox_id: message_id for message_id, inbox_id in FCM_RECEIVED.findall(log)}


def active_push_records(student):
    dump = student.adb('shell', 'dumpsys', 'notification', '--noredact')
    active = dump.partition('  Notification List:')[2].split('\n  Snoozed notifications:', 1)[0]
    records = []
    for record in re.split(r'(?m)^\s+NotificationRecord\(', active):
        identity = PUSH_TAG.match(record.split(': ', 1)[-1])
        title = re.search(r'android\.title=String \(([^\r\n]*)\)', record)
        if identity and title:
            records.append((title.group(1), *identity.groups()))
    return records


def system_notice(student, title):
    nodes = student.driver.find_elements(
        AppiumBy.XPATH, '//*[@package="com.android.systemui" and @text=' + json.dumps(title) + ']',
    )
    return [node for node in nodes if node.is_displayed()]


def notification(student, title, previous_inbox_ids, expected_inbox_id=None):
    print(f'Student: waiting for {title}', flush=True)
    student.driver.open_notifications()
    allow_pending_after = time.monotonic() + 12

    def find():
        found = system_notice(student, title)
        if found:
            matches = [record for record in active_push_records(student) if record[0] == title
                       and (expected_inbox_id is None or record[2] == expected_inbox_id)]
            if len(matches) == 1:
                return found[-1], matches[0]
        if time.monotonic() >= allow_pending_after:
            pending = system_notice(student, PENDING_NOTIFICATION_TITLE)
            if len(pending) == 1:
                records = [record for record in active_push_records(student)
                           if record[0] == PENDING_NOTIFICATION_TITLE]
                if len(records) == 1:
                    inbox_id = records[0][2]
                    if inbox_id == expected_inbox_id or (
                        expected_inbox_id is None and inbox_id not in previous_inbox_ids
                        and inbox_id in fcm_messages(student)
                    ):
                        return pending[0], records[0]
        # Expand only StudyBuddy rows when Android hides individual cards.
        expand = student.driver.find_elements(
            AppiumBy.XPATH,
            "//*[@resource-id='com.android.systemui:id/expandableNotificationRow' and .//*[@text='StudyBuddy']]"
            "//*[@content-desc='Expand' or @content-desc='Expand notification']",
        )
        if expand:
            expand[0].click()
        return None
    result = wait(find, 120, 'real Android notification: '+title)
    student.shot(title+'-received')
    return result


def notification_record_ids(record):
    displayed_title, student_uid, inbox_id = record
    _, announcement_id = inbox_id.rsplit('_', 1)
    request_id = UUID(bytes=hashlib.md5(
        f'{student_uid}/{inbox_id}/android-reply'.encode(), usedforsecurity=False,
    ).digest(), version=3)
    return {'announcementId': announcement_id, 'studentInboxId': inbox_id,
            'androidNotificationTitle': displayed_title,
            'directReplyRequestId': str(request_id),
            'expectedReplyDocumentId': f'{student_uid}~{announcement_id}~{request_id}'}


def fcm_receipt(student, inbox_id):
    return wait(lambda: fcm_messages(student).get(inbox_id), 60, 'FCM receive event for this exact inbox record')


@pytest.fixture(scope='module')
def delivered_announcement(devices):
    teacher, student = devices
    examples = [
        {'course': 'Database Systems', 'subject': 'Revision Topics',
         'body': 'Please review SQL joins and database normalization before our next Database Systems lesson. Reply to confirm that you received the revision topics.',
         'reply': 'Thank you, teacher. I received the database revision topics and will prepare for our next lesson.'},
        {'course': 'Mobile Programming', 'subject': 'Class Notes',
         'body': 'Please review Android notification channels before our next Mobile Programming lesson. Reply to confirm that you received the class notes.',
         'reply': 'Thank you, teacher. I received the Mobile Programming notes and will review them before our next lesson.'},
    ]
    rotation_file = ROOT / 'verification' / 'e2e-course-rotation.json'
    index = int(json.loads(rotation_file.read_text()).get('nextIndex', 0)) if rotation_file.exists() else 0
    example = examples[index % len(examples)]
    title = f"{example['course']} - {example['subject']} (E2E {uuid4().hex[:12]})"
    body, reply = example['body'], example['reply']
    evidence = {'title': title, 'body': body, 'expectedReply': reply, 'lesson': example['course']}
    evidence_path = OUT / 'announcement.json'
    evidence_path.write_text(json.dumps(evidence, indent=2), encoding='utf-8')
    try:
        previous_inbox_ids = send(teacher, student, title, body, lesson=example['course'])
        evidence['submittedViaTeacherUi'] = True
        evidence_path.write_text(json.dumps(evidence, indent=2), encoding='utf-8')
        rotation_file.write_text(json.dumps({'nextIndex': (index + 1) % len(examples)}))
        teacher.shot('01-teacher-sent')
        return evidence, previous_inbox_ids
    except Exception:
        student.shot('delivery-failure')
        teacher.shot('delivery-failure')
        raise


def test_01_teacher_sends_student_receives(devices, delivered_announcement):
    _, student = devices
    evidence, previous_inbox_ids = delivered_announcement
    title, body = evidence['title'], evidence['body']
    try:
        notice, record = notification(student, title, previous_inbox_ids)
        evidence.update(notification_record_ids(record))
        evidence_path = OUT / 'announcement.json'
        evidence['fcmMessageId'] = fcm_receipt(student, evidence['studentInboxId'])
        evidence_path.write_text(json.dumps(evidence, indent=2), encoding='utf-8')
        student.shot('01-student-received')
        student.driver.execute_script('mobile: clickGesture', {'elementId': notice.id})
        wait(lambda: student.driver.current_activity.endswith('.PushInboxActivity'),
             30, 'announcement detail activity after tapping the notification')
        student.text(title, scroll=True)
        student.text(body, scroll=True)
        student.shot('01-student-opened-announcement')
        evidence['openedMatchingAnnouncement'] = True
        evidence_path.write_text(json.dumps(evidence, indent=2), encoding='utf-8')
        (OUT / '01-result.json').write_text(json.dumps({'result': 'PASS', 'title': title,
            'checks': ['teacher UI sends one announcement', 'matching FCM receive event on student device',
                       'matching Android notification on student device',
                       'notification tap opens the matching announcement title and body']}, indent=2))
    except Exception:
        student.shot('01-open-failure')
        raise


def test_02_student_replies_teacher_receives(devices, delivered_announcement):
    teacher, student = devices
    evidence, previous_inbox_ids = delivered_announcement
    title, reply = evidence['title'], evidence['expectedReply']
    try:
        print('Student: replying to the SAME class notes notification', flush=True)
        student.adb('shell', 'input', 'keyevent', 'KEYCODE_HOME')
        _, record = notification(student, title, previous_inbox_ids, evidence.get('studentInboxId'))
        if record[0] != title and not evidence.get('openedMatchingAnnouncement'):
            raise AssertionError('The pending notification must first be matched to the announcement by opening it')
        evidence.update(notification_record_ids(record))
        (OUT / 'announcement.json').write_text(json.dumps(evidence, indent=2), encoding='utf-8')
        # Reply actions from other notifications must never be selected.
        def current_row():
            for label in dict.fromkeys((title, record[0])):
                elements = system_notice(student, label)
                if len(elements) == 1:
                    if label == PENDING_NOTIFICATION_TITLE:
                        pending_ids = {inbox_id for visible_title, _, inbox_id in active_push_records(student)
                                       if visible_title == label}
                        if pending_ids != {evidence['studentInboxId']}:
                            continue
                    return elements[0].find_element(AppiumBy.XPATH, SYSTEM_UI_ROW)
            return None

        def reply_action():
            row = current_row()
            if row is None:
                return None
            actions = row.find_elements(AppiumBy.XPATH, ".//*[@text='Reply']")
            if actions:
                return actions[0]
            expand = row.find_elements(AppiumBy.ACCESSIBILITY_ID, 'Expand')
            if expand:
                student.driver.execute_script('mobile: clickGesture', {'elementId': expand[0].id})
            return None
        action = wait(reply_action, 25, 'Reply action in the matching notification')
        print('Student: writing Direct Reply', flush=True)
        student.driver.execute_script('mobile: clickGesture', {'elementId': action.id})
        field = wait(lambda: (row := current_row()) and row.find_elements(AppiumBy.CLASS_NAME, 'android.widget.EditText'),
                     20, 'SystemUI RemoteInput in the matching notification')[0]
        student.driver.execute_script('mobile: clickGesture', {'elementId': field.id})
        field.send_keys(reply)
        wait(lambda: field.get_attribute('text') == reply, 8, 'verified RemoteInput text')
        student.shot('02-direct-reply-typed')
        input_row = field.find_element(AppiumBy.XPATH, SYSTEM_UI_ROW)
        send_buttons = input_row.find_elements(AppiumBy.XPATH, ".//*[@content-desc='Send' or @text='Send']")
        assert len(send_buttons) == 1, 'Matching notification must have exactly one Send action'
        student.driver.execute_script('mobile: clickGesture', {'elementId': send_buttons[0].id})
        teacher.main()
        teacher.click('Notifications')
        teacher.text('Student replies', scroll=True)
        print('Teacher: waiting for the student confirmation under the SAME announcement', flush=True)
        def matching_reply():
            texts = [n.attrib['text'] for n in ET.fromstring(teacher.driver.page_source).iter()
                     if n.attrib.get('text')]
            return any(text == reply and index >= 2 and texts[index - 2] == title
                       for index, text in enumerate(texts))
        wait(matching_reply, 120, 'student confirmation under the class notes announcement')
        teacher.text(reply)
        teacher.shot('02-teacher-received-reply')
        student.shot('02-reply-sent')
        print('CONFIRMED: student reply is visible to the teacher: ' + reply, flush=True)
        (OUT / '02-result.json').write_text(json.dumps({'result': 'PASS', 'title': title, 'reply': reply,
            'replyDocumentId': evidence['expectedReplyDocumentId'],
            'sameAnnouncementAsDeliveryTest': True, 'announcementsSent': 1,
            'checks': ['Direct Reply on the first notification', 'verified RemoteInput text',
                       'matching confirmation under the same teacher announcement']}, indent=2))
    except Exception:
        student.shot('02-failure')
        teacher.shot('02-failure')
        raise
