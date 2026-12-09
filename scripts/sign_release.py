"""Signs the unsigned release APK with the QuickNote key, outside the source tree.

Reads the key only from the environment (GitHub Actions secrets) and refuses any other certificate,
so a release can never be signed with a key that would stop updates from installing over the old app.
"""
import base64
import hashlib
import os
import pathlib
import subprocess
import tempfile
from version import version

# SHA-256 of the QuickNote release certificate (alias "quicknote").
EXPECTED_CERT = '81a8b07f43b6dd224ed21a4c89bb7d7aeee2db575393e370c78f2c9f4d6bfc5c'
BUILD_TOOLS = '35.0.0'


def run(*args, capture=False):
    return subprocess.run(args, check=True, text=True, capture_output=capture)


name = version()
build_tools = pathlib.Path(os.environ.get('ANDROID_HOME', os.environ.get('ANDROID_SDK_ROOT', ''))) / 'build-tools' / BUILD_TOOLS
java = pathlib.Path(os.environ['JAVA_HOME']) / 'bin' / 'java'
dist = pathlib.Path('dist')
dist.mkdir(exist_ok=True)
with tempfile.TemporaryDirectory(prefix='quicknote-sign-', dir=os.environ.get('RUNNER_TEMP')) as temp:
    temp = pathlib.Path(temp)
    key = temp / 'release.jks'
    key.write_bytes(base64.b64decode(os.environ['QUICKNOTE_KEYSTORE_B64'], validate=True))
    key.chmod(0o600)
    password = temp / 'password.txt'
    password.write_text(os.environ['QUICKNOTE_KEYSTORE_PASSWORD'])
    password.chmod(0o600)
    # apksigner reads each file: password once, so the key password needs its own file.
    key_password = temp / 'key-password.txt'
    key_password.write_text(os.environ['QUICKNOTE_KEYSTORE_PASSWORD'])
    key_password.chmod(0o600)
    aligned = temp / 'aligned.apk'
    run(str(build_tools / 'zipalign'), '-f', '-p', '4', 'app/build/outputs/apk/release/app-release-unsigned.apk', str(aligned))
    apk = dist / f'QuickNote-{name}.apk'
    apksigner = str(build_tools / 'lib' / 'apksigner.jar')
    run(str(java), '-jar', apksigner, 'sign', '--ks', str(key), '--ks-key-alias', 'quicknote', '--ks-pass', f'file:{password}',
        '--key-pass', f'file:{key_password}', '--v4-signing-enabled', 'false', '--out', str(apk), str(aligned))
    result = run(str(java), '-jar', apksigner, 'verify', '--verbose', '--print-certs', str(apk), capture=True)
    if f'certificate SHA-256 digest: {EXPECTED_CERT}' not in result.stdout:
        raise ValueError('Unexpected signing certificate')
    badging = run(str(build_tools / 'aapt'), 'dump', 'badging', str(apk), capture=True).stdout
    if "name='com.quicknote.app'" not in badging or f"versionName='{name}'" not in badging:
        raise ValueError('APK metadata does not match release')
(dist / 'SHA256SUMS.txt').write_text(''.join(
    f'{hashlib.sha256(p.read_bytes()).hexdigest()}  {p.name}\n' for p in sorted(dist.iterdir()) if p.suffix == '.apk'))
print(f'Verified signed release {name}.')
