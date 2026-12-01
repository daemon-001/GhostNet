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


def adapter(state, role, mode):
    return next((a for a in state[role]['adapters'] if a['mode'] == mode), {})


def ble_bootstrap():
    """BLE carries consent and the signed link policy; the mode under test is then forced manually."""
    for role in ('moto', 'pixel'):
        command(role, 'enable', mode='BLE')
    wait_for('bootstrap: BLE live on both', lambda s: all(live(s, r, 'BLE') for r in ('moto', 'pixel')), 65)
    if not all(peer(api('/state'), r).get('trust') == 'TRUSTED' for r in ('moto', 'pixel')):
        for role in ('moto', 'pixel'):
            command(role, 'accept')
        wait_for('bootstrap: mutual contact consent', lambda s: all(peer(s, r).get('trust') == 'TRUSTED' for r in ('moto', 'pixel')))


def manual_exchange(mode, label):
    command('moto', 'select', mode=mode)
    wait_for(f'manual {mode} agreed by both phones', lambda s: selected(s, mode))
    exchange(mode, label)
    command('moto', 'select', mode='AUTO')


def dialog(text):
    print(f'ACTION REQUIRED: {text}', flush=True)


def run_radio_case(case):
    """Cases needing Android system dialogs. Not part of 'all'."""
    ble_bootstrap()
    if case == 'classic':
        for role in ('moto', 'pixel'):
            command(role, 'enable', mode='BLUETOOTH_CLASSIC')
        command('pixel', 'discoverable')
        dialog('Pixel: allow Bluetooth discoverability')
        wait_for('Classic: Moto finds a GhostNet candidate', lambda s: len(adapter(s, 'moto', 'BLUETOOTH_CLASSIC').get('candidates', [])) > 0, 180)
        command('moto', 'classic')
        dialog('both phones: confirm the Bluetooth pairing code')
        wait_for('Classic: authenticated path live on both', lambda s: all(live(s, r, 'BLUETOOTH_CLASSIC') for r in ('moto', 'pixel')), 180)
        manual_exchange('BLUETOOTH_CLASSIC', 'manual Classic')
        for role in ('moto', 'pixel'):
            command(role, 'disable', mode='BLUETOOTH_CLASSIC')
    if case == 'direct':
        for role in ('moto', 'pixel'):
            command(role, 'enable', mode='WIFI_DIRECT')
        wait_for('Direct: Moto finds a GhostNet service', lambda s: len(s['moto'].get('direct', {}).get('candidates', [])) > 0, 75)
        command('moto', 'direct')
        dialog('Pixel: accept the Wi-Fi Direct invitation')
        wait_for('Direct: authenticated path live on both', lambda s: all(live(s, r, 'WIFI_DIRECT') for r in ('moto', 'pixel')), 180)
        manual_exchange('WIFI_DIRECT', 'manual Direct')
        for role in ('moto', 'pixel'):
            command(role, 'disable', mode='WIFI_DIRECT')
    if case == 'hotspot':
        # The Pixel hosts: it has STA+AP concurrency, so its wireless ADB link survives. The USB Moto joins.
        command('pixel', 'enable', mode='HOTSPOT')
        wait_for('Hotspot: Pixel hosting', lambda s: adapter(s, 'pixel', 'HOTSPOT').get('state') == 'HOSTING', 30)
        command('pixel', 'hotspotInvite')
        wait_for('Hotspot: invitation reached Moto over BLE', lambda s: len(adapter(s, 'moto', 'HOTSPOT').get('candidates', [])) > 0, 30)
        command('moto', 'hotspotAccept')
        dialog('Moto: approve joining the GhostNet hotspot')
        wait_for('Hotspot: authenticated path live on both', lambda s: all(live(s, r, 'HOTSPOT') for r in ('moto', 'pixel')), 180)
        manual_exchange('HOTSPOT', 'manual Hotspot')
        command('pixel', 'disable', mode='HOTSPOT')


def run(case, usb):
    if case in ('classic', 'direct', 'hotspot'):
        run_radio_case(case)
        return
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
    parser.add_argument('--case', choices=['all', 'lan', 'ble', 'recovery', 'strict', 'classic', 'direct', 'hotspot'], default='all')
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
