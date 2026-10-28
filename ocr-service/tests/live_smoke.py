"""Opt-in local smoke test. Processes only the supplied synthetic fixture.

python tests/live_smoke.py --fixture ../ocr-eval/fixtures/pharmacy_invoice_01.png
"""
import argparse
import json
from pathlib import Path
import time
import urllib.request
import urllib.error
import uuid
import threading


def health(base):
    with urllib.request.urlopen(base + '/health', timeout=5) as response:
        return json.load(response)


def extract(base, fixture):
    boundary = 'medical-smoke-' + uuid.uuid4().hex
    content = (f'--{boundary}\r\nContent-Disposition: form-data; name="documentType"\r\n\r\nPHARMACY_INVOICE\r\n'
               f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="synthetic-invoice{fixture.suffix}"\r\n'
               f'Content-Type: {"application/pdf" if fixture.suffix.lower() == ".pdf" else "image/png"}\r\n\r\n').encode() + fixture.read_bytes() + f'\r\n--{boundary}--\r\n'.encode()
    request = urllib.request.Request(base + '/extract', data=content,
                                    headers={'Content-Type': 'multipart/form-data; boundary=' + boundary})
    with urllib.request.urlopen(request, timeout=430) as response:
        return json.load(response)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--fixture', type=Path, required=True)
    parser.add_argument('--base', default='http://127.0.0.1:8088')
    parser.add_argument('--output', type=Path, default=Path('../tmp/ocr-warm-worker-smoke.json'))
    args = parser.parse_args()
    deadline = time.monotonic() + 180
    while True:
        try:
            before = health(args.base)
            if before['status'] == 'ok':
                break
        except (urllib.error.URLError, TimeoutError):
            pass
        if time.monotonic() >= deadline:
            raise RuntimeError('Worker did not become ready')
        time.sleep(2)
    report = {'initial_health': before, 'runs': []}
    print(json.dumps({'ready': True, 'worker_pid': before['worker_pid']}), flush=True)
    for index in range(2):
        result, errors = [], []
        def perform():
            try:
                result.append(extract(args.base, args.fixture))
            except Exception as error:
                errors.append(type(error).__name__)
        start = time.monotonic()
        work = threading.Thread(target=perform)
        work.start()
        time.sleep(1)
        health_start = time.monotonic()
        during = health(args.base)
        health_seconds = time.monotonic() - health_start
        work.join(timeout=435)
        response = result[0] if result else {'available': False, 'reasonCode': errors or 'NO_RESPONSE'}
        after = health(args.base)
        summary = dict(run=index + 1, seconds=round(time.monotonic()-start, 2), available=response.get('available'),
                       reason=response.get('reasonCode'), lines=len(response.get('lines', [])),
                       header_amount=response.get('amount'),
                       line_amounts=[line.get('netAmount') for line in response.get('lines', [])],
                       worker_pid=after.get('worker_pid'), health_during_request_seconds=round(health_seconds, 3),
                       worker_state_during_request=during.get('worker_state'))
        report['runs'].append(summary)
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, indent=2), encoding='utf-8')
        print(json.dumps(summary), flush=True)
        if not response.get('available'):
            break


if __name__ == '__main__':
    main()
