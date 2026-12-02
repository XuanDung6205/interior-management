"""Run the packaged demo or SePay CLI with a private Sandbox configuration.

No token/secret appears in command arguments or output. Never calls a live API.
The CLI OAuth session is separate from API Access and requires `sepay login` once.
"""
import argparse
import ctypes
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from ctypes import wintypes
import urllib.request
import urllib.error
import release

ROOT = Path(__file__).resolve().parents[1]
ALLOWED = {'SEPAY_ENABLED', 'SEPAY_BANK', 'SEPAY_ACCOUNT_NUMBER', 'SEPAY_ACCOUNT_HOLDER',
           'SEPAY_WEBHOOK_SECRET', 'SEPAY_API_TOKEN', 'SEPAY_WEBHOOK_ID',
           'SEPAY_AUTOMATION_ENABLED', 'SEPAY_PAYMENT_TTL_SECONDS',
           'SEPAY_RECONCILIATION_INTERVAL_SECONDS', 'SEPAY_BATCH_SIZE',
           'SEPAY_LATE_RECONCILIATION_HOURS', 'SEPAY_REFUNDS_ENABLED'}
# Payment Gateway (hosted card / QR / NAPAS QR page). Sandbox keys only; the app refuses anything else.
GATEWAY_ALLOWED = {'SEPAY_PG_MERCHANT_ID', 'SEPAY_PG_SECRET_KEY'}
GATEWAY_PASSED = GATEWAY_ALLOWED | {'SEPAY_PG_ENABLED'}
DATABASE_KEYS = {'DB_PASSWORD', 'DB_HOST', 'DB_PORT', 'DB_USERNAME'}


def _windows_kill_on_parent_exit_job():
    """Create a Windows job that terminates assigned children when this CLI exits."""
    kernel32 = ctypes.WinDLL('kernel32', use_last_error=True)
    kernel32.CreateJobObjectW.argtypes = [ctypes.c_void_p, wintypes.LPCWSTR]
    kernel32.CreateJobObjectW.restype = wintypes.HANDLE
    kernel32.SetInformationJobObject.argtypes = [wintypes.HANDLE, ctypes.c_int, ctypes.c_void_p, wintypes.DWORD]
    kernel32.SetInformationJobObject.restype = wintypes.BOOL

    class BasicLimitInformation(ctypes.Structure):
        _fields_ = [
            ('PerProcessUserTimeLimit', ctypes.c_int64), ('PerJobUserTimeLimit', ctypes.c_int64),
            ('LimitFlags', wintypes.DWORD), ('MinimumWorkingSetSize', ctypes.c_size_t),
            ('MaximumWorkingSetSize', ctypes.c_size_t), ('ActiveProcessLimit', wintypes.DWORD),
            ('Affinity', ctypes.c_size_t), ('PriorityClass', wintypes.DWORD), ('SchedulingClass', wintypes.DWORD),
        ]

    class IoCounters(ctypes.Structure):
        _fields_ = [('ReadOperationCount', ctypes.c_uint64), ('WriteOperationCount', ctypes.c_uint64),
                    ('OtherOperationCount', ctypes.c_uint64), ('ReadTransferCount', ctypes.c_uint64),
                    ('WriteTransferCount', ctypes.c_uint64), ('OtherTransferCount', ctypes.c_uint64)]

    class ExtendedLimitInformation(ctypes.Structure):
        _fields_ = [('BasicLimitInformation', BasicLimitInformation), ('IoInfo', IoCounters),
                    ('ProcessMemoryLimit', ctypes.c_size_t), ('JobMemoryLimit', ctypes.c_size_t),
                    ('PeakProcessMemoryUsed', ctypes.c_size_t), ('PeakJobMemoryUsed', ctypes.c_size_t)]

    kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
    kernel32.CloseHandle.restype = wintypes.BOOL
    kernel32.AssignProcessToJobObject.argtypes = [wintypes.HANDLE, wintypes.HANDLE]
    kernel32.AssignProcessToJobObject.restype = wintypes.BOOL

    job = kernel32.CreateJobObjectW(None, None)
    if not job:
        raise ctypes.WinError(ctypes.get_last_error())
    limits = ExtendedLimitInformation()
    limits.BasicLimitInformation.LimitFlags = 0x2000  # JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
    if not kernel32.SetInformationJobObject(job, 9, ctypes.byref(limits), ctypes.sizeof(limits)):
        error = ctypes.WinError(ctypes.get_last_error())
        kernel32.CloseHandle(job)
        raise error
    return kernel32, job


def run_managed(command, env, cwd):
    """Keep the local app attached to this terminal and clean up its process tree on exit."""
    if os.name != 'nt':
        return subprocess.call(command, env=env, cwd=cwd)

    kernel32, job = _windows_kill_on_parent_exit_job()
    process = None
    try:
        process = subprocess.Popen(command, env=env, cwd=cwd)
        if not kernel32.AssignProcessToJobObject(job, wintypes.HANDLE(process._handle)):
            raise ctypes.WinError(ctypes.get_last_error())
        return process.wait()
    except KeyboardInterrupt:
        if process and process.poll() is None:
            process.terminate()
            process.wait()
        return 130
    finally:
        if process and process.poll() is None:
            process.terminate()
            process.wait()
        kernel32.CloseHandle(job)


def database_environment(path):
    """Read only database connection values missing from the shell environment."""
    path = Path(path)
    if not path.is_file():
        return {}
    values = {}
    for line in path.read_text(encoding='utf-8-sig').splitlines():
        key, separator, value = line.strip().partition('=')
        if separator and key in DATABASE_KEYS and key not in os.environ and value:
            values[key] = value
    return values


def private_environment(path, required=True):
    values = {}
    path = Path(path)
    if not path.is_file() and required:
        raise ValueError('Private SePay configuration file is missing.')
    lines = path.read_text(encoding='utf-8-sig').splitlines() if path.is_file() else []
    for line in lines:
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        key, separator, value = line.partition('=')
        if not separator or key not in ALLOWED or key in values or any(ord(c) < 32 for c in value):
            raise ValueError('Invalid private SePay configuration. Only documented SEPAY_* keys are allowed.')
        values[key] = value
    env = dict(os.environ)
    # Never let an inherited CLI --api-base or alternate environment redirect OAuth credentials.
    for name in list(env):
        if name.startswith('SEPAY_'):
            del env[name]
    env.update(values, SEPAY_NO_UPDATE_NOTIFIER='1')
    return env


def gateway_environment(path):
    """Optional private gateway keys. Both keys present turns online payment on; a missing file leaves it off."""
    path = Path(path)
    if not path.is_file():
        return {}
    values = {}
    for line in path.read_text(encoding='utf-8-sig').splitlines():
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        key, separator, value = line.partition('=')
        if not separator or key not in GATEWAY_ALLOWED or key in values or not value or any(ord(c) < 33 for c in value):
            raise ValueError('Invalid private SePay gateway configuration. Only SEPAY_PG_MERCHANT_ID and SEPAY_PG_SECRET_KEY are allowed.')
        values[key] = value
    if values.keys() == GATEWAY_ALLOWED:
        values['SEPAY_PG_ENABLED'] = 'true'
    return values


def sepay_cli():
    installed = ROOT / 'target/sepay-work/cli/sepay.exe'
    command = str(installed) if installed.is_file() else shutil.which('sepay')
    if not command:
        raise ValueError('Install official SePay CLI first; see docs/SEPAY_SANDBOX.md.')
    return command


def api_check(env):
    token = env.get('SEPAY_API_TOKEN', '')
    if not token:
        raise ValueError('Missing private SEPAY_API_TOKEN.')
    request = urllib.request.Request('https://userapi-sandbox.sepay.vn/v2/bank-accounts',
        headers={'Authorization': 'Bearer ' + token, 'Accept': 'application/json',
                 'User-Agent': 'InteriorManagement-Sandbox/1.0'})
    # For this diagnostics-only GET do not follow redirects with the token.
    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, req, fp, code, msg, headers, newurl):
            return None
    try:
        with urllib.request.build_opener(NoRedirect).open(request, timeout=10) as response:
            raw = response.read(65537)
            if len(raw) > 65536:
                raise ValueError('Sandbox response exceeded the diagnostics size limit.')
            body = json.loads(raw)
    except (urllib.error.URLError, OSError, json.JSONDecodeError):
        raise ValueError('Cannot verify Sandbox API access; no secret or provider body is printed.') from None
    accounts = body.get('data')
    if body.get('status') != 'success' or not isinstance(accounts, list):
        raise ValueError('Unexpected Sandbox account response.')
    found = any(a.get('account_number') == env.get('SEPAY_ACCOUNT_NUMBER') for a in accounts)
    print(json.dumps({'sandboxApiConnected': True, 'configuredTestAccountFound': found}))
    if not found:
        raise ValueError('Configured test account is not in this Sandbox company.')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['check', 'run', 'login', 'listen'])
    parser.add_argument('--config', type=Path, default=ROOT / '.env.sepay.local')
    parser.add_argument('--gateway-config', type=Path, default=ROOT / '.env.sepaypg.local')
    parser.add_argument('--env-file', type=Path, default=ROOT / '.env', help='Source of DB_PASSWORD when the shell has none.')
    parser.add_argument('--database', default='furniture_shop_dev')
    parser.add_argument('--port', type=int, default=8086)
    parser.add_argument('--windows-trust', action='store_true', help='Use Windows trusted root certificates for this Java process (Windows only; TLS remains verified).')
    args = parser.parse_args()
    try:
        if not 1 <= args.port <= 65535:
            raise ValueError('Invalid local application port.')
        env = private_environment(args.config, required=args.action != 'run')
        if args.action == 'check':
            api_check(env)
            return 0
        if args.action == 'run':
            os.environ.update(database_environment(args.env_file))
            # prepare_run keeps the existing packaged-config, local DB and checksum guards.
            command, child = release.prepare_run(release.RELEASE_DIR / release.JAR_NAME,
                                                    args.database, args.port)
            gateway = gateway_environment(args.gateway_config)
            for key in ALLOWED:
                child.pop(key, None)
                if key in env:
                    child[key] = env[key]
            for key in GATEWAY_PASSED:
                child.pop(key, None)
            child.update(gateway)
            if args.windows_trust:
                if os.name != 'nt':
                    raise ValueError('--windows-trust is available only on Windows.')
                command[1:1] = ['-Djavax.net.ssl.trustStoreType=Windows-ROOT', '-Djavax.net.ssl.trustStore=NONE']
            print('Starting local SePay Sandbox demo on port ' + str(args.port)
                  + ('; online payment (card, QR, NAPAS QR) on' if gateway.get('SEPAY_PG_ENABLED') else '; online payment off unless .env sets SEPAY_PG_*'), flush=True)
            return run_managed(command, env=child, cwd=ROOT)
        command = [sepay_cli()]
        if args.action == 'login':
            command += ['login', '--profile', 'interior-sandbox', '--scopes', 'read']
        else:
            webhook = env.get('SEPAY_WEBHOOK_ID', '')
            if not re.fullmatch(r'[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}', webhook):
                raise ValueError('Set the nonsecret SEPAY_WEBHOOK_ID from the Dashboard.')
            command += ['webhook', 'listen', '--env', 'sandbox', '--profile', 'interior-sandbox',
                        '--webhook', webhook, '--forward',
                        f'localhost:{args.port}/api/payments/sepay/webhook', '--no-color']
        return subprocess.call(command, env=env, cwd=ROOT)
    except (ValueError, OSError):
        # Config/HTTP exceptions can include sensitive strings; use only a controlled summary.
        print('SePay setup failed. Check the private config, CLI login, local DB and release; no secret values are printed.', file=sys.stderr)
        return 1


if __name__ == '__main__':
    sys.exit(main())
