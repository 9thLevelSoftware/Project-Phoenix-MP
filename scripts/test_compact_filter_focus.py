"""Record a manual inline-filter TalkBack session on an owned Android emulator.

Start on Single Exercise with both panels closed. Drive the actual reader with
its gestures, not adb key events. Screenshots corroborate layout; only record
speech or focus you actually observed. Empty or unobserved steps are NOT RUN.
"""
import argparse
import json
from pathlib import Path
import subprocess


def steps():
    for category, other in [('Body part', 'Gear'), ('Gear', 'Body part')]:
        yield f'With both panels closed, focus {category}. Record label, count and state.'
        yield f'Activate {category}. Record focus and expanded announcement.'
        yield 'Traverse all options forward and backward. Record first/last and any skips.'
        yield 'Toggle one option on and off. Record both announcements and count changes.'
        yield f'Return to {category} and collapse it. Record focus and state.'
        yield f'Open {category}, then switch directly to {other}. Record focus and state.'
        yield 'Immediately move to Search, change the query and observe focus after results update.'
        yield 'Clear the query and close the active panel before continuing.'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('serial')
    parser.add_argument('output_dir', type=Path)
    args = parser.parse_args()

    def adb(*command):
        return subprocess.check_output(['adb', '-s', args.serial, *command])

    services = adb('shell', 'dumpsys', 'accessibility')
    if not all(marker in services for marker in (b'touchExplorationEnabled=true', b'Service[label=TalkBack')):
        parser.exit(1, 'Active TalkBack with touch exploration not confirmed.\n')
    args.output_dir.mkdir(parents=True, exist_ok=False)
    with (args.output_dir / 'observations.jsonl').open('x') as log:
        for i, instruction in enumerate(steps(), 1):
            print(f'{i}. {instruction}')
            observation = input('Observed focus/speech/behavior (blank = NOT RUN): ').strip()
            frame = None
            if observation:
                png = adb('exec-out', 'screencap', '-p')
                if not png.startswith(b'\x89PNG\r\n\x1a\n'):
                    raise ValueError('screencap did not return a PNG')
                frame = f'{i:02}.png'
                (args.output_dir / frame).write_bytes(png)
            print(json.dumps(dict(serial=args.serial, step=instruction, observation=observation or 'NOT RUN', frame=frame)), file=log, flush=True)
    print('Manual observations saved; no automatic reader verdict.')


if __name__ == '__main__':
    main()
