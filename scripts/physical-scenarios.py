"""Assertions for the opt-in two-phone native harness; all traffic stays on owned QA identities."""
import argparse
import json
from pathlib import Path
import subprocess
import time
from urllib.request import Request, urlopen

BASE = 'http://127.0.0.1:17990'
RESULTS = []
STAMP = str(int(time.time()))


def api(path, payload=None):
    data = None if payload is None else json.dumps(payload).encode()
    request = Request(BASE + path, data=data, headers={'Content-Type': 'application/json'})
    with urlopen(request, timeout=5) as response:
        return json.load(response)


def wait_for(label, predicate, timeout=45):
    start = time.monotonic()
    last = {}
    while time.monotonic() - start < timeout:
        last = api('/state')
        if all(role in last for role in ('moto', 'pixel')) and predicate(last):
            elapsed = round(time.monotonic() - start, 2)
            RESULTS.append({'check': label, 'seconds': elapsed, 'passed': True})
            print(f'PASS {label} ({elapsed}s)', flush=True)
            return last
        time.sleep(0.4)
    failure = Path(__file__).resolve().parent.parent/'build'/'physical-tests'/'last-failure.json'
    failure.write_text(json.dumps(last, indent=2), encoding='utf-8')
    summary = {role: {key: value.get(key) for key in ('error', 'ble', 'rejection', 'rejections', 'enabled')} for role, value in last.items()}
    raise AssertionError(f'{label}: timeout; {json.dumps(summary)}')


def command(role, kind, **values):
    submitted = api('/command', {'role': role, 'type': kind, **values})
    wait_for(f'{role} {kind} {values.get("mode", "")}'.strip(),
             lambda states: states[role]['sequence'] >= submitted['sequence'], timeout=25)
    state = api('/state')[role]
    if state['error']:
        raise AssertionError(f'{role} {kind}: {state["error"]}')


def peer(state, role):
    return next((p for p in state[role]['peers'] if p['name'].startswith('QA ')), {})


def live(state, role, mode):
    return any(p['mode'] == mode and p['online'] for p in peer(state, role).get('paths', []))


def selected(state, mode):
    return all(peer(state, role).get('selected') == mode for role in ('moto', 'pixel'))


def exchange(mode, label):
    texts = {role: f'[GhostNet QA] {STAMP} {label} from {role}' for role in ('moto', 'pixel')}
    for role, text in texts.items():
        command(role, 'send', text=text)
    def delivered(states):
        for role, text in texts.items():
            own = [m for m in states[role]['messages'] if m['text'] == text and m['outgoing']]
            other = 'pixel' if role == 'moto' else 'moto'
            received = [m for m in states[other]['messages'] if m['text'] == text and not m['outgoing']]
            if len(own) != 1 or len(received) != 1 or own[0]['state'] != 'DELIVERED' or own[0]['mode'] != mode or received[0]['mode'] != mode:
                return False
        return True
    wait_for(f'{label}: bidirectional ciphertext/recipient receipts via {mode}', delivered, 35)


def run(case, usb):
    if case in ('recovery', 'strict'):
        for role in ('moto', 'pixel'):
            command(role, 'enable', mode='LOCAL_WIFI')
        wait_for('recovery setup: Wi-Fi path', lambda s: all(live(s, r, 'LOCAL_WIFI') for r in ('moto', 'pixel')))
        for role in ('moto', 'pixel'):
            command(role, 'accept')
            command(role, 'select', mode='AUTO')
            command(role, 'enable', mode='BLE')
        wait_for('recovery setup: both paths live', lambda s: selected(s, 'LOCAL_WIFI') and all(live(s, r, 'BLE') for r in ('moto', 'pixel')), 65)
    if case in ('all', 'lan'):
        for role in ('moto', 'pixel'):
            command(role, 'enable', mode='LOCAL_WIFI')
        wait_for('two authenticated Local Wi-Fi paths', lambda s: selected(s, 'LOCAL_WIFI'))
        for role in ('moto', 'pixel'):
            command(role, 'accept')
        wait_for('mutual contact consent', lambda s: all(peer(s, r).get('trust') == 'TRUSTED' for r in ('moto', 'pixel')))
        exchange('LOCAL_WIFI', 'LAN')
    if case in ('all', 'ble'):
        for role in ('moto', 'pixel'):
            command(role, 'enable', mode='BLE')
        wait_for('BLE live beside Wi-Fi', lambda s: all(live(s, r, 'BLE') for r in ('moto', 'pixel')), 65)
        command('moto', 'select', mode='BLE')
        wait_for('manual BLE agreed by both phones', lambda s: selected(s, 'BLE'))
        exchange('BLE', 'manual BLE')
        print('Checking BLE beyond the former 18-second failure deadline…', flush=True)
        until = time.monotonic()+25
        while time.monotonic() < until:
            states = api('/state')
            assert all(live(states, r, 'BLE') for r in ('moto', 'pixel')), 'BLE dropped during stability check'
            time.sleep(1)
        RESULTS.append({'check': 'BLE stayed authenticated for 25 seconds', 'passed': True})
        exchange('BLE', 'stable BLE')
        command('moto', 'select', mode='AUTO')
        wait_for('Auto upgrades to live Wi-Fi', lambda s: selected(s, 'LOCAL_WIFI'))
    if case in ('all', 'recovery'):
        if not usb:
            raise ValueError('--usb serial is required; the wireless ADB phone Wi-Fi is never disabled')
        try:
            subprocess.run(['adb', '-s', usb, 'shell', 'svc', 'wifi', 'disable'], check=True)
            wait_for('Wi-Fi loss falls back to BLE', lambda s: selected(s, 'BLE'), 30)
            exchange('BLE', 'Wi-Fi off fallback')
        finally:
            subprocess.run(['adb', '-s', usb, 'shell', 'svc', 'wifi', 'enable'], check=True)
        wait_for('Wi-Fi return reconnects and upgrades Auto', lambda s: selected(s, 'LOCAL_WIFI'), 60)
        exchange('LOCAL_WIFI', 'Wi-Fi returned')
        for cycle in range(2):
            command('moto', 'dropBle')
            wait_for(f'BLE native reconnect cycle {cycle+1}', lambda s: all(live(s, r, 'BLE') for r in ('moto', 'pixel')), 45)
            assert selected(api('/state'), 'LOCAL_WIFI'), 'Auto abandoned the better Wi-Fi path'
    if case in ('all', 'strict'):
        command('moto', 'select', mode='LOCAL_WIFI')
        command('moto', 'disable', mode='LOCAL_WIFI')
        wait_for('manual Wi-Fi waits while BLE remains live', lambda s: peer(s, 'moto').get('state') == 'WAITING_FOR_MODE' and live(s, 'moto', 'BLE'))
        text = f'[GhostNet QA] {STAMP} queued strict Wi-Fi'
        command('moto', 'send', text=text)
        time.sleep(3)
        current = api('/state')
        assert any(m['text'] == text and m['state'] == 'QUEUED' for m in current['moto']['messages'])
        assert not any(m['text'] == text for m in current['pixel']['messages']), 'manual mode leaked over BLE'
        command('moto', 'enable', mode='LOCAL_WIFI')
        wait_for('manual queued message resumes over returning Wi-Fi', lambda s: any(m['text'] == text and m['state'] == 'DELIVERED' and m['mode'] == 'LOCAL_WIFI' for m in s['moto']['messages']), 45)
        command('moto', 'select', mode='AUTO')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--case', choices=['all', 'lan', 'ble', 'recovery', 'strict'], default='all')
    parser.add_argument('--usb')
    args = parser.parse_args()
    output = Path(__file__).resolve().parent.parent/'build'/'physical-tests'/f'results-{args.case}.json'
    try:
        run(args.case, args.usb)
    except Exception as error:
        RESULTS.append({'check': 'scenario failed', 'passed': False, 'error': str(error)})
        raise
    finally:
        output.write_text(json.dumps(RESULTS, indent=2), encoding='utf-8')
