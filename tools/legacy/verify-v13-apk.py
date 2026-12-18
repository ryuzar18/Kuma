#!/usr/bin/env python3
"""Verify a private Kuma v13 APK without reading or requiring keystore credentials."""
import argparse
import hashlib
import json
import os
import re
import struct
import subprocess
import zipfile
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument('apk', type=Path)
parser.add_argument('--reference-apk', type=Path)
parser.add_argument('--output', type=Path)
args = parser.parse_args()
if not args.apk.is_file():
    raise SystemExit(f'APK not found: {args.apk}')
sdk = Path(os.environ.get('ANDROID_HOME', os.environ.get('ANDROID_SDK_ROOT', str(Path.home() / 'Android/Sdk'))))
versions = sorted((x for x in (sdk / 'build-tools').iterdir() if (x / 'apksigner').is_file()),
                  key=lambda x: tuple(int(n) for n in re.findall(r'\d+', x.name)))
if not versions:
    raise SystemExit('Android SDK build-tools required')
tools = versions[-1]

def run(tool, *arguments):
    result = subprocess.run([str(tools / tool), *map(str, arguments)], capture_output=True, text=True)
    if result.returncode:
        raise SystemExit(result.stdout + result.stderr)
    return result.stdout + result.stderr

badging = run('aapt', 'dump', 'badging', args.apk)
identity = "package: name='im.rey.kuma.privateplayer' versionCode='10004' versionName='1.0.4'"
assert identity in badging, 'Package/version identity mismatch'
assert "native-code: 'arm64-v8a'" in badging, 'APK is not ARM64-only'
assert "sdkVersion:'26'" in badging, 'Minimum SDK is not API 26'
permissions = run('aapt', 'dump', 'permissions', args.apk)
assert 'android.permission.INTERNET' not in permissions, 'Unexpected Internet permission'
signature = run('apksigner', 'verify', '--verbose', '--print-certs', args.apk)
assert 'Verified using v2 scheme (APK Signature Scheme v2): true' in signature, 'APK v2 signature verification failed'
cert_match = re.search(r'Signer #1 certificate SHA-256 digest: (\w+)', signature)
assert cert_match, 'Signing certificate digest missing'
certificate_sha256 = cert_match.group(1)
reference_match = None
reference = None
if args.reference_apk:
    if not args.reference_apk.is_file():
        raise SystemExit(f'Reference APK not found: {args.reference_apk}')
    reference_badging = run('aapt', 'dump', 'badging', args.reference_apk)
    assert "package: name='im.rey.kuma.privateplayer' versionCode='10003' versionName='1.0.3'" in reference_badging, 'Reference is not the delivered v12 APK'
    reference_signature = run('apksigner', 'verify', '--print-certs', args.reference_apk)
    reference_cert_match = re.search(r'Signer #1 certificate SHA-256 digest: (\w+)', reference_signature)
    assert reference_cert_match, 'Reference certificate digest missing'
    reference = {
        'apk': str(args.reference_apk.resolve()),
        'sha256': hashlib.sha256(args.reference_apk.read_bytes()).hexdigest(),
        'signingCertificateSha256': reference_cert_match.group(1),
    }
    reference_match = certificate_sha256 == reference_cert_match.group(1)
    assert reference_match, 'Signing certificate differs from delivered v12 APK'
alignment = run('zipalign', '-c', '-P', '16', '-v', '4', args.apk)
assert 'Verification successful' in alignment, '16 KiB ZIP alignment check failed'
native = []
with zipfile.ZipFile(args.apk) as archive:
    assert archive.testzip() is None, 'ZIP integrity check failed'
    for name in archive.namelist():
        if name.startswith('lib/') and name.endswith('.so'):
            assert name.startswith('lib/arm64-v8a/'), name
            data = archive.read(name)
            assert data[:5] == b'\x7fELF\x02', f'Invalid ARM64 ELF: {name}'
            assert struct.unpack_from('<H', data, 18)[0] == 183, f'Not AArch64: {name}'
            phoff = struct.unpack_from('<Q', data, 32)[0]
            phentsize, phnum = struct.unpack_from('<HH', data, 54)
            loads = []
            for index in range(phnum):
                kind, flags, offset, vaddr, paddr, filesz, memsz, align = struct.unpack_from('<IIQQQQQQ', data, phoff + index * phentsize)
                if kind == 1:
                    assert align >= 16384 and (vaddr - offset) % 16384 == 0, f'ELF segment is not 16 KiB aligned: {name}'
                    loads.append(align)
            assert loads, f'No PT_LOAD segments: {name}'
            native.append({'path': name, 'elfMachine': 'AArch64', 'loadAlignmentBytes': loads})
    assert [item['path'] for item in native] == ['lib/arm64-v8a/libkuma_arm64.so'], 'Unexpected native library set'
    assert 'assets/third-party-notices.txt' in archive.namelist()
    assert 'assets/LICENSE-Apache-2.0.txt' in archive.namelist()

result = {
    'apk': str(args.apk.resolve()),
    'bytes': args.apk.stat().st_size,
    'sha256': hashlib.sha256(args.apk.read_bytes()).hexdigest(),
    'package': 'im.rey.kuma.privateplayer',
    'versionCode': 10004,
    'versionName': '1.0.4',
    'minimumSdk': 26,
    'arm64Only': True,
    'native': native,
    'zipIntegrity': 'PASS',
    'zipalign16KiB': 'PASS',
    'signatureV2': 'PASS',
    'signingCertificateSha256': certificate_sha256,
    'referenceCertificateMatches': reference_match,
    'reference': reference,
    'internetPermission': False,
    'androidDeviceAcceptance': 'NOT RUN; no device or emulator available',
    'androidProviderAcceptance': 'NOT RUN; no device or provider test harness available',
    'buildTools': tools.name,
}
text = json.dumps(result, indent=2) + '\n'
if args.output:
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(text)
print(text)
