"""Real teacher UI -> FCM -> student SystemUI tests. No Firebase writes or mock sender.
Run through Run-TwoDeviceTests.ps1. Credentials come only from environment.
"""
import json
import os
from pathlib import Path
import subprocess
import time
import warnings
import xml.etree.ElementTree as ET

import pytest
from selenium.common.exceptions import NoSuchElementException, StaleElementReferenceException, WebDriverException
from appium import webdriver
from appium.options.android import UiAutomator2Options
from appium.webdriver.common.appiumby import AppiumBy

ROOT = Path(__file__).resolve().parents[2]
PKG = 'com.studybuddy.app'
ADB = str(Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk/platform-tools/adb.exe')
OUT = ROOT / 'verification' / ('e2e-' + time.strftime('%Y%m%d-%H%M%S'))
OUT.mkdir(parents=True, exist_ok=True)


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


class Device:
    def __init__(self, serial, port, role):
        self.serial, self.role = serial, role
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
            'appium:disableWindowAnimation': True,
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
        x, h = size['width']//2, size['height']
        self.driver.swipe(x, int(h*(.3 if down else .78)), x, int(h*(.78 if down else .3)), 450)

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
                remote = '/sdcard/e2e-failure.png'
                self.adb('shell', 'screencap', '-p', remote)
                self.adb('pull', remote, str(OUT / f'{name}-{self.role}.png'))
            except Exception:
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
        # A previous notification may leave PushInboxActivity above MainActivity.
        # Restart only during setup; reopen immediately so FCM is not force-stopped.
        self.adb('shell', 'am', 'force-stop', PKG)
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
        self.fill_field('Email', email)
        self.fill_field('Password', password, secret=True)
        self.hide_keyboard()
        assert self.form_field('Email').get_attribute('text') == email, 'Email input was lost'
        password_size = len(password)
        entered_size = len(self.form_field('Password').get_attribute('text') or '')
        assert entered_size == password_size, 'Password input was lost'
        button = 'Teacher sign-in' if self.role == 'teacher' else 'Student sign-in'
        assert self.text(button).is_enabled(), 'Sign-in button is disabled after verified input'
        self.click(button)
        self.text('Sign out', timeout=45)
        print(f'{self.role}: login complete', flush=True)
        try:
            self.adb('shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS')
        except subprocess.CalledProcessError:
            pass


@pytest.fixture(scope='module')
def devices():
    password = os.environ.get('STUDYBUDDY_TEST_PASSWORD')
    assert password, 'Set STUDYBUDDY_TEST_PASSWORD before running'
    teacher = student = None
    try:
        teacher = Device(os.environ.get('TEACHER_SERIAL', 'emulator-5556'), 8201, 'teacher')
        student = Device(os.environ.get('STUDENT_SERIAL', 'emulator-5558'), 8202, 'student')
        teacher.login(os.environ.get('TEACHER_EMAIL', 'teacher@test.com'), password)
        student.login(os.environ.get('STUDENT_EMAIL', 'student2@test.com'), password)
        yield teacher, student
    except Exception:
        for device in (teacher, student):
            if device:
                device.shot('setup-failure')
        raise
    finally:
        for device in (teacher, student):
            if device:
                try:
                    device.driver.quit()
                except WebDriverException as exc:
                    warnings.warn('Android automation cleanup failed: ' + str(exc).split('Stacktrace:')[0][:300])


def send(teacher, student, title, body, lesson=None):
    print(f'Teacher: creating {title}', flush=True)
    student.main()
    student.adb('shell', 'input', 'keyevent', 'KEYCODE_HOME')
    teacher.adb('shell', 'am', 'force-stop', PKG)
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
    if lesson:
        teacher.click('Link a lesson, assignment or exam', scroll=True)
        teacher.click('Lesson: ' + lesson, scroll=True)
        print('Teacher: linked lesson ' + lesson, flush=True)
    teacher.text('Search by name or email', scroll=True)
    fields = teacher.driver.find_elements(AppiumBy.CLASS_NAME, 'android.widget.EditText')
    search = teacher.driver.find_element(AppiumBy.XPATH, "//android.widget.EditText[.//*[@text='Search by name or email']]")
    assert search is not None, 'Student search field missing'
    search.send_keys(os.environ.get('STUDENT_EMAIL', 'student2@test.com'))
    teacher.hide_keyboard()
    teacher.click('Deselect All', scroll=True)
    teacher.text(os.environ.get('STUDENT_EMAIL', 'student2@test.com'), scroll=True)
    boxes = [box for box in teacher.driver.find_elements(AppiumBy.CLASS_NAME, 'android.widget.CheckBox')
             if box.is_displayed() and box.rect['y'] > search.rect['y'] + search.rect['height']]
    assert len(boxes) == 1, 'Exactly one filtered student must be visible'
    boxes[0].click()
    teacher.shot(title+'-selected')
    print('Teacher: sending announcement', flush=True)
    teacher.click('Send Now', scroll=True)
    teacher.text('Student replies', timeout=90)


def notification(student, title):
    print(f'Student: waiting for {title}', flush=True)
    student.driver.open_notifications()
    def find():
        found = student.nodes(title)
        if found:
            return found[-1]
        # Expand StudyBuddy groups when Android hides individual children.
        tree = ET.fromstring(student.driver.page_source)
        for node in tree.iter('node'):
            if node.attrib.get('content-desc', '').lower() in ('expand', 'expand notification'):
                elements = student.driver.find_elements(AppiumBy.ACCESSIBILITY_ID, node.attrib['content-desc'])
                if elements:
                    elements[0].click()
                    break
        return None
    result = wait(find, 120, 'real Android notification: '+title)
    student.shot(title+'-received')
    return result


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
    title = example['course'] + ' - ' + example['subject'] + ' (' + time.strftime('%d %b %H:%M:%S') + ')'
    body, reply = example['body'], example['reply']
    try:
        send(teacher, student, title, body, lesson=example['course'])
        notification(student, title)
        rotation_file.write_text(json.dumps({'nextIndex': (index + 1) % len(examples)}))
        teacher.shot('01-teacher-sent')
        (OUT / 'announcement.json').write_text(json.dumps({'title': title, 'body': body,
            'expectedReply': reply, 'lesson': example['course'], 'announcementsSent': 1}, indent=2))
        return {'title': title, 'body': body, 'reply': reply}
    except Exception:
        student.shot('delivery-failure')
        teacher.shot('delivery-failure')
        raise


def test_01_teacher_sends_student_receives(devices, delivered_announcement):
    teacher, student = devices
    title = delivered_announcement['title']
    student.text(title)
    student.shot('01-student-received')
    (OUT / '01-result.json').write_text(json.dumps({'result': 'PASS', 'title': title,
        'checks': ['teacher UI sends one announcement', 'matching Android notification on student device',
                   'notification kept available for Direct Reply']}, indent=2))


def test_02_student_replies_teacher_receives(devices, delivered_announcement):
    teacher, student = devices
    title, reply = delivered_announcement['title'], delivered_announcement['reply']
    try:
        print('Student: replying to the SAME class notes notification', flush=True)
        notification(student, title)
        # Reply actions from other notifications must never be selected.
        row_xpath = "./ancestor::*[@resource-id='com.android.systemui:id/expandableNotificationRow'][1]"
        def current_row():
            return student.text(title).find_element(AppiumBy.XPATH, row_xpath)
        def reply_action():
            row = current_row()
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
        field = wait(lambda: student.driver.find_elements(AppiumBy.CLASS_NAME, 'android.widget.EditText'), 20, 'SystemUI RemoteInput')[0]
        student.driver.execute_script('mobile: clickGesture', {'elementId': field.id})
        field.send_keys(reply)
        wait(lambda: field.get_attribute('text') == reply, 8, 'verified RemoteInput text')
        student.shot('02-direct-reply-typed')
        input_row = field.find_element(AppiumBy.XPATH, row_xpath)
        send_buttons = input_row.find_elements(AppiumBy.XPATH, ".//*[@content-desc='Send' or @text='Send']")
        assert len(send_buttons) == 1, 'Matching notification must have exactly one Send action'
        student.driver.execute_script('mobile: clickGesture', {'elementId': send_buttons[0].id})
        teacher.main()
        teacher.click('Notifications')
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
            'sameAnnouncementAsDeliveryTest': True, 'announcementsSent': 1,
            'checks': ['Direct Reply on the first notification', 'verified RemoteInput text',
                       'matching confirmation under the same teacher announcement']}, indent=2))
    except Exception:
        student.shot('02-failure')
        teacher.shot('02-failure')
        raise
