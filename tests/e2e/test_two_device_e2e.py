"""Real teacher UI -> FCM -> student SystemUI tests. No Firebase writes or mock sender.
Run through Run-TwoDeviceTests.ps1. Credentials come only from environment.
"""
import json
import os
from pathlib import Path
import subprocess
import time
import uuid
import xml.etree.ElementTree as ET

import pytest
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
        except Exception as exc:
            last = type(exc).__name__
        time.sleep(1)
    raise AssertionError(f'Timed out waiting for {description}; last error: {last}')


class Device:
    def __init__(self, serial, port, role):
        self.serial, self.role = serial, role
        opts = UiAutomator2Options().load_capabilities({
            'platformName': 'Android', 'appium:automationName': 'UiAutomator2',
            'appium:udid': serial, 'appium:systemPort': port,
            'appium:noReset': True, 'appium:newCommandTimeout': 300,
            'appium:uiautomator2ServerInstallTimeout': 120000,
            'appium:uiautomator2ServerLaunchTimeout': 120000,
            'appium:adbExecTimeout': 120000,
        })
        self.driver = webdriver.Remote(os.environ.get('APPIUM_URL', 'http://127.0.0.1:4723'), options=opts)

    def adb(self, *args):
        return subprocess.check_output([ADB, '-s', self.serial, *args], timeout=60, encoding='utf-8')

    def nodes(self, text):
        return self.driver.find_elements(AppiumBy.ANDROID_UIAUTOMATOR,
                                        'new UiSelector().text(' + json.dumps(text) + ')')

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
        self.text(text, scroll).click()

    def shot(self, name):
        self.driver.save_screenshot(str(OUT / f'{name}-{self.role}.png'))
        (OUT / f'{name}-{self.role}.xml').write_text(self.driver.page_source, encoding='utf-8')

    def main(self):
        self.adb('shell', 'cmd', 'statusbar', 'collapse')
        self.adb('shell', 'am', 'start', '-W', '-n', PKG+'/.MainActivity')

    def hide_keyboard(self):
        if self.driver.is_keyboard_shown():
            self.driver.hide_keyboard()

    def login(self, email, password):
        # A previous notification may leave PushInboxActivity above MainActivity.
        # Restart only during setup; reopen immediately so FCM is not force-stopped.
        self.adb('shell', 'am', 'force-stop', PKG)
        self.main()
        wait(lambda: self.nodes('Sign out') or self.nodes('Student sign-in'), 90, 'login or home')
        if self.nodes('Sign out'):
            self.click('Sign out')
        self.text('Student sign-in')
        fields = self.driver.find_elements(AppiumBy.CLASS_NAME, 'android.widget.EditText')
        assert len(fields) == 2, 'Expected email and password fields'
        fields[0].clear()
        fields[0].send_keys(email)
        fields[1].send_keys(password)
        self.hide_keyboard()
        self.click('Teacher sign-in' if self.role == 'teacher' else 'Student sign-in')
        self.text('Sign out', timeout=90)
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
                device.driver.save_screenshot(str(OUT / f'setup-failure-{device.role}.png'))
        raise
    finally:
        for device in (teacher, student):
            if device:
                device.driver.quit()


def send(teacher, student, title, body):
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
    teacher.click('Send Now', scroll=True)
    teacher.text('Student replies', timeout=90)


def notification(student, title):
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


def test_01_send_receive_open(devices):
    teacher, student = devices
    title = 'E2E Delivery ' + uuid.uuid4().hex[:8]
    body = 'This announcement was sent automatically from the teacher device.'
    try:
        send(teacher, student, title, body)
        notification(student, title).click()
        student.text(title)
        student.text(body)
        student.text('Reply to teacher')
        student.shot('01-opened-announcement')
        teacher.shot('01-teacher-sent')
        (OUT / '01-result.json').write_text(json.dumps({'result': 'PASS', 'title': title,
            'checks': ['teacher UI Send Now', 'student Android notification', 'notification tap opens matching title and body']}, indent=2))
    except Exception:
        student.shot('01-failure')
        teacher.shot('01-failure')
        raise


def test_02_direct_reply(devices):
    teacher, student = devices
    title = 'E2E Reply ' + uuid.uuid4().hex[:8]
    reply = 'Automatic student reply ' + uuid.uuid4().hex[:8]
    try:
        send(teacher, student, title, 'Please reply directly from the Android notification.')
        notification(student, title)
        if not student.nodes('Reply'):
            elements = student.driver.find_elements(AppiumBy.ACCESSIBILITY_ID, 'Expand')
            if elements:
                elements[-1].click()
        student.click('Reply')
        field = wait(lambda: student.driver.find_elements(AppiumBy.CLASS_NAME, 'android.widget.EditText'), 20, 'SystemUI RemoteInput')[0]
        field.send_keys(reply)
        student.shot('02-direct-reply-typed')
        send_buttons = student.driver.find_elements(AppiumBy.ACCESSIBILITY_ID, 'Send')
        if send_buttons:
            send_buttons[-1].click()
        else:
            student.click('Send')
        teacher.main()
        teacher.click('Notifications')
        teacher.text(reply, timeout=120)
        teacher.text(title)
        visible_text = [n.attrib['text'] for n in ET.fromstring(teacher.driver.page_source).iter()
                        if n.attrib.get('text')]
        reply_index = visible_text.index(reply)
        assert reply_index >= 2 and visible_text[reply_index - 2] == title, 'Reply belongs to a different announcement'
        teacher.shot('02-teacher-received-reply')
        student.shot('02-reply-sent')
        (OUT / '02-result.json').write_text(json.dumps({'result': 'PASS', 'title': title, 'reply': reply,
            'checks': ['real student notification', 'SystemUI RemoteInput', 'matching reply under correct teacher announcement']}, indent=2))
    except Exception:
        student.shot('02-failure')
        teacher.shot('02-failure')
        raise
