#!/usr/bin/env python3
"""Build an unsigned Korean or English N Performance Dash APK for Android 4.4."""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent


def executable(folder, name):
    program = name + ('.exe' if os.name == 'nt' else '')
    return str(folder / program) if folder else program


def run(*args):
    subprocess.run([str(arg) for arg in args], check=True)


def build(work, sdk, tools, language, output):
    java_bin = Path(os.environ['JAVA_HOME']) / 'bin' if os.environ.get('JAVA_HOME') else None
    platform = sdk / 'platforms/android-19/android.jar'
    d8 = tools / 'lib/d8.jar'
    aapt = executable(tools, 'aapt2')
    for dependency in (platform, d8, Path(aapt)):
        if not dependency.is_file():
            raise SystemExit(f'Missing Android SDK file: {dependency}')

    app = work / 'app'
    shutil.copytree(ROOT / 'app', app, ignore=shutil.ignore_patterns('.DS_Store', '._*'))
    if language == 'en':
        from localize import apply_english
        apply_english(app)

    classes = work / 'classes'
    classes.mkdir()
    sources = sorted((app / 'src').rglob('*.java'))
    args = work / 'sources.txt'
    args.write_text(''.join(f'"{p.as_posix()}"\n' for p in sources), encoding='utf-8')
    run(executable(java_bin, 'javac'), '-encoding', 'UTF-8', '-g:none', '-source', '8',
        '-target', '8', '-bootclasspath', platform, '-d', classes, '@' + str(args))
    jar = work / 'classes.jar'
    with zipfile.ZipFile(jar, 'w') as archive:
        for path in sorted(classes.rglob('*.class')):
            archive.write(path, path.relative_to(classes).as_posix())
    run(executable(java_bin, 'java'), '-cp', d8, 'com.android.tools.r8.D8', '--release',
        '--min-api', '19', '--lib', platform, '--output', work, jar)

    resources = work / 'resources.zip'
    apk = work / 'unsigned.apk'
    run(aapt, 'compile', '--dir', app / 'res', '-o', resources)
    run(aapt, 'link', '-I', platform, '--manifest', app / 'AndroidManifest.xml',
        '--min-sdk-version', '19', '--target-sdk-version', '19', '-o', apk, resources)
    with zipfile.ZipFile(apk, 'a', compression=zipfile.ZIP_DEFLATED) as archive:
        archive.write(work / 'classes.dex', 'classes.dex')
        for path in sorted((app / 'assets').rglob('*')):
            if path.is_file():
                archive.write(path, path.relative_to(app).as_posix())
    with zipfile.ZipFile(apk) as archive:
        if archive.testzip() or len(set(archive.namelist())) != len(archive.namelist()):
            raise ValueError('Invalid APK archive')
    os.replace(apk, output)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--language', choices=('ko', 'en'), default='ko')
    parser.add_argument('--sdk', type=Path, default=os.environ.get('ANDROID_HOME'))
    parser.add_argument('--build-tools', type=Path, help='Defaults to SDK Build-Tools 35.0.0')
    parser.add_argument('--output', type=Path)
    args = parser.parse_args()
    if not args.sdk:
        parser.error('Set ANDROID_HOME or pass --sdk.')
    tools = args.build_tools or args.sdk / 'build-tools/35.0.0'
    output = args.output or ROOT / 'build' / f'N-Performance-Dash-{args.language}-unsigned.apk'
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as folder:
        build(Path(folder).resolve(), args.sdk, tools, args.language, output)
    print(output)


if __name__ == '__main__':
    main()
