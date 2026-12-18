#!/usr/bin/env python3
"""Verify a private Kuma APK. No keystore or signing passwords are required."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import tempfile
import zipfile

parser=argparse.ArgumentParser()
parser.add_argument('apk',type=Path)
parser.add_argument('--reference-apk',type=Path,help='Optional previously signed APK to compare the public signing certificate')
parser.add_argument('--output',type=Path)
args=parser.parse_args()
sdk=Path(os.environ.get('ANDROID_HOME',os.environ.get('ANDROID_SDK_ROOT',str(Path.home()/'Android/Sdk'))))
versions=sorted((p for p in (sdk/'build-tools').iterdir() if (p/'apksigner').is_file()),key=lambda p:tuple(int(n) for n in re.findall(r'\d+',p.name)))
if not versions:raise SystemExit('Android SDK build-tools required')
tools=versions[-1]
def run(name,*params):
    r=subprocess.run([str(tools/name),*map(str,params)],capture_output=True,text=True)
    if r.returncode:raise SystemExit(r.stdout+r.stderr)
    return r.stdout+r.stderr
badging=run('aapt','dump','badging',args.apk)
assert "package: name='im.rey.kuma.privateplayer' versionCode='10002' versionName='1.0.2'" in badging
assert "native-code: 'arm64-v8a'" in badging
assert "sdkVersion:'26'" in badging
permissions=run('aapt','dump','permissions',args.apk)
assert 'android.permission.INTERNET' not in permissions
signature=run('apksigner','verify','--verbose','--print-certs',args.apk)
assert 'Verified using v2 scheme (APK Signature Scheme v2): true' in signature
cert=re.search(r'Signer #1 certificate SHA-256 digest: (\w+)',signature).group(1)
reference_match=None
if args.reference_apk:
    ref=run('apksigner','verify','--print-certs',args.reference_apk)
    reference_match=cert==re.search(r'Signer #1 certificate SHA-256 digest: (\w+)',ref).group(1)
    assert reference_match,'Signing certificate differs from reference APK'
alignment=run('zipalign','-c','-P','16','-v','4',args.apk)
assert 'Verification successful' in alignment
native=[]
with zipfile.ZipFile(args.apk) as z:
    assert z.testzip() is None
    for name in z.namelist():
        if name.startswith('lib/') and name.endswith('.so'):
            assert name.startswith('lib/arm64-v8a/'),name
            data=z.read(name)
            assert data[:5]==b'\x7fELF\x02'
            assert struct.unpack_from('<H',data,18)[0]==183,'Not AArch64'
            phoff=struct.unpack_from('<Q',data,32)[0]
            phentsize,phnum=struct.unpack_from('<HH',data,54)
            loads=[]
            for i in range(phnum):
                typ,flags,offset,vaddr,paddr,filesz,memsz,align=struct.unpack_from('<IIQQQQQQ',data,phoff+i*phentsize)
                if typ==1:
                    assert align>=16384 and (vaddr-offset)%16384==0
                    loads.append(align)
            assert loads
            native.append({'path':name,'elf_machine':'AArch64','load_alignment_bytes':loads})
    assert [n['path'] for n in native]==['lib/arm64-v8a/libkuma_arm64.so']
    assert 'assets/third-party-notices.txt' in z.namelist()
    assert 'assets/LICENSE-Apache-2.0.txt' in z.namelist()
result={
    'apk':str(args.apk.resolve()),'bytes':args.apk.stat().st_size,
    'sha256':hashlib.sha256(args.apk.read_bytes()).hexdigest(),
    'package':'im.rey.kuma.privateplayer','versionCode':10002,'versionName':'1.0.2',
    'minimumSdk':26,'arm64Only':True,'native':native,
    'zipIntegrity':'PASS','zipalign_16KiB':'PASS','signatureV2':'PASS',
    'signingCertificateSha256':cert,'referenceCertificateMatches':reference_match,
    'internetPermission':False,
    'deviceInstallationPlaybackSubtitlesAndTvMirroring':'NOT TESTED'
}
text=json.dumps(result,indent=2)+'\n'
if args.output:args.output.write_text(text)
print(text)
