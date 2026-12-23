"""Check TalkBack's visible focus ring on an owned Android emulator (adb + Pillow).

Start on the closed English Single Exercise picker with TalkBack enabled. Supply UI
Automator XML captured on the same device/viewport with menus closed and open;
we avoid running UI Automator during the test because it can suppress TalkBack.
"""
import argparse
import io
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

from PIL import Image


def bounds(xml, label):
    root = ET.parse(xml).getroot()
    # Compose exposes text as a child of the actionable node.
    matches = [n for n in root.iter('node') if n.get('clickable') == 'true'
               and any(c.get('text') == label for c in n.iter('node'))]
    if len(matches) != 1:
        raise ValueError(f'{xml}: expected one clickable {label!r}, found {len(matches)}')
    return tuple(map(int, re.findall(r'\d+', matches[0].attrib['bounds'])))


def main():
    p = argparse.ArgumentParser(description=__doc__)
    for arg in ('serial', 'closed_xml', 'menu_xml', 'trigger_label', 'output_dir'):
        p.add_argument(arg)
    p.add_argument('--keyboard', action='store_true', help='focus the opener with Tab and activate with Enter')
    a = p.parse_args()
    out = Path(a.output_dir)
    out.mkdir(parents=True, exist_ok=False)
    trigger, done = bounds(a.closed_xml, a.trigger_label), bounds(a.menu_xml, 'Done')

    def adb(*args):
        return subprocess.check_output(['adb', '-s', a.serial, *map(str, args)])

    def tap(rect):
        x, y, r, b = rect
        adb('shell', 'input', 'tap', (x+r)//2, (y+b)//2)

    def wait_window(popup):
        deadline = time.monotonic() + 5
        while time.monotonic() < deadline:
            dump = adb('shell', 'dumpsys', 'window').decode()
            focus = next((s for s in dump.splitlines() if 'mCurrentFocus=' in s), '')
            if ('Pop-Up Window' if popup else 'com.devil.phoenixproject') in focus:
                return
            time.sleep(.1)
        raise AssertionError(f'unexpected focused window: {focus}')

    def capture_ring():
        png = adb('exec-out', 'screencap', '-p')
        im = Image.open(io.BytesIO(png)).convert('RGB')
        rgb = im.tobytes()
        mask = Image.new('1', im.size)
        mask.putdata([g > 135 and g > r*1.45 and g > b*1.6
                      for r, g, b in zip(rgb[0::3], rgb[1::3], rgb[2::3])])
        return png, mask.getbbox()

    def on_trigger(ring):
        return ring and all(abs(x-y) <= 12 for x, y in zip(ring, trigger))

    services = adb('shell', 'dumpsys', 'accessibility')
    assert b'touchExplorationEnabled=true' in services and b'Service[label=TalkBack' in services
    wait_window(False)
    failed = []
    for action in ('done', 'back', 'outside'):
        if a.keyboard:
            for _ in range(40):
                png, ring = capture_ring()
                if on_trigger(ring):
                    (out / (action + '-opener.png')).write_bytes(png)
                    break
                adb('shell', 'input', 'keyevent', 'TAB')
            else:
                raise AssertionError('keyboard traversal did not reach trigger')
            adb('shell', 'input', 'keyevent', 'ENTER')
        else:
            tap(trigger)
        wait_window(True)
        adb('shell', 'input', 'keyevent', 'TAB')  # start from an option, not the host
        if action == 'done':
            tap(done)
        elif action == 'back':
            adb('shell', 'input', 'keyevent', 'BACK')
        else:
            # Above or below the anchored popup, outside the trigger row.
            adb('shell', 'input', 'tap', trigger[0]+1,
                trigger[1]-12 if done[1] > trigger[1] else trigger[3]+12)
        wait_window(False)
        time.sleep(4)  # TalkBack restores its previous window focus asynchronously
        png, ring = capture_ring()
        (out / (action + '.png')).write_bytes(png)
        print(f'{action}: ring={ring}, expected={trigger}')
        if not on_trigger(ring):
            failed.append(action)
    assert not failed, f'focus did not return after {failed}'


if __name__ == '__main__':
    main()
