#!/usr/bin/env python3
"""Publish unsigned APK chunks and strictly synthetic evidence; never signing keys."""
import hashlib, json, os, pathlib, re, shutil, subprocess, sys
sys.dont_write_bytecode = True
from ci_git_publish import push_tree
from network_scope_artifacts import copy_network_scope_evidence
from caret_ime_guard import assert_public_diagnostic_text

DIAGNOSTIC_TEXT_SUFFIXES = frozenset(('.json', '.txt', '.log', '.xml', '.raw', '.jsonl', '.yml', '.yaml',
                                    '.md', '.py', '.js', '.html', '.css', '.csv', '.pom', '.properties',
                                    '.gradle', '.java', '.kt', '.conf', '.cfg', '.ini', '.sh'))


def scan_public_diagnostics(directory):
    """Refuse unfiltered text before forming the public Git index; binaries stay exact."""
    for path in sorted(directory.rglob('*')):
        if path.is_file() and path.suffix.lower() in DIAGNOSTIC_TEXT_SUFFIXES:
            with path.open('rb') as stream:
                raw = stream.read(16 * 1024 * 1024 + 1)
            assert_public_diagnostic_text(path, raw)

from source_route_report_privacy import prepare_stage as prepare_source_route_stage
root = pathlib.Path(__file__).resolve().parents[2]
out = root / 'work/gecko-integration'
stage = out / 'public'
stage.mkdir(parents=True, exist_ok=True)
if (out / 'reply-handoff-host-results.json').exists():
    shutil.copy2(out / 'reply-handoff-host-results.json', stage / 'reply-handoff-host-results.json')
if (out / 'update-parallel-host-results.json').exists():
    shutil.copy2(out / 'update-parallel-host-results.json', stage / 'update-parallel-host-results.json')
source = subprocess.check_output(['git', 'rev-parse', 'HEAD'], text=True).strip()
settings=(root/'app/build.gradle').read_text()
version=re.search(r"versionName '([0-9]+\.[0-9]+\.[0-9]+)'",settings).group(1)
version_code=int(re.search(r'versionCode ([0-9]+)',settings).group(1))
manifest = {'sourceCommit': source, 'runId': os.environ['GITHUB_RUN_ID'], 'runAttempt': os.environ.get('GITHUB_RUN_ATTEMPT','1'), 'version':version,'versionCode':version_code,'googleLogin': 'not-tested', 'artifacts': []}
chromium_build = out / 'chromium-build.json'
if chromium_build.is_file():
    from chromium_release_publication import read_json, write_feature_chunks
    manifest['chromiumBuild'] = read_json(chromium_build)
    feature = root / 'work/chromium-release/unsigned/chromium-master.apk'
    if feature.is_file():
        manifest['chromiumFeatureChunks'] = write_feature_chunks(manifest['chromiumBuild'], feature, stage)
for abi in ['arm64-v8a']:
    apk = root / f'app/build/outputs/apk/release/app-{abi}-release-unsigned.apk'
    if not apk.exists():
        continue
    data = apk.read_bytes()
    artifact = {'abi': abi, 'bytes': len(data), 'sha256': hashlib.sha256(data).hexdigest(), 'signing': 'unsigned', 'chunks': []}
    for index, offset in enumerate(range(0, len(data), 60_000_000)):
        part = data[offset:offset+60_000_000]
        name = f'PocketChat-{version}-{abi}.apk.part{index:02d}'
        (stage / name).write_bytes(part)
        artifact['chunks'].append({'file': name, 'bytes': len(part), 'sha256': hashlib.sha256(part).hexdigest()})
    manifest['artifacts'].append(artifact)
for name in ['build.log', 'native-test.log', 'emulator.log', 'runner-health.txt', 'update-fixture-preparation.log', 'bridge-host-results.json', 'reading-host-results.json', 'reading-focus-host-results.json', 'cookie-host-results.json', 'update-host-results.json', 'update-transfer-host-results.json', 'update-transfer-results.json', 'region-host-results.json', 'update-ui.xml', 'update-installer-ui.xml', 'update-ui.png', 'device-results.json', 'device-route-trace.json', 'device-native-events.txt', 'device-screen.png', 'last-device-log.txt', 'production-ui.xml', 'failure-screen.png', 'failure-ui.xml']:
    if (out / name).exists():
        shutil.copy2(out / name, stage / name)
for name in ['appearance-receipts-host.log', 'appearance-state-desktop-results.json', 'appearance-state-android-results.json',
             'network-recovery-host-results.json', 'network-recovery-real-probes-host-results.json',
             'download-persistence-host-results.json', 'download-pending-viewer-host-results.json', 'download-index-host-results.json',
             'download-names-before-host-results.json', 'download-names-host-results.json', 'cookie-coalescing-host-results.json']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for pattern in ['appearance-web-*.jsonl', 'appearance-web-*.log', 'appearance-web-*.txt', 'appearance-web-*.raw']:
    for item in out.glob(pattern):shutil.copy2(item,stage/item.name)
for name in ['network-performance-results.json','network-performance-failure-log.txt','quiet-notification-results.json','quiet-notification-failure-log.txt','compact-chrome-results.json','ui-visual-results.json','ui-build-comparison.json','ui-visual-log.txt','ui-visual-failure.png','ui-visual-failure.xml','snapshot-host-results.json','reply-observation-host-results.json','reply-binding-host-results.json','interaction-host-results.json','gecko-performance-results.json','gecko-performance-failure-log.txt','gecko-performance-screen.png','network-pool-host-results.json','latency-probe-host-results.json','native-probe-results.json','native-probe-log.txt','native-probe-failure-log.txt','gecko-pool-results.json','gecko-pool-server.json','gecko-pool-server-failure.json','gecko-pool-log.txt','gecko-pool-failure-log.txt','browser-runtime-policy-host-results.json','original-website-policy-host-results.json','update-route-results.json','update-route-log.txt','update-route-failure-log.txt','update-route-host-wire.json']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for name in ['device-readiness-observations.json','device-failure-runtime.json']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for name in ['device-event-sequence-failure.json', 'device-event-sequence-filtered.log',
             'device-event-sequence-expected.stdout.log', 'device-event-sequence-expected.stderr.log',
             'device-event-sequence-current.stdout.log', 'device-event-sequence-current.stderr.log']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for name in ['source-route-terminal-host-results.json']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for name in ['preconnect-results.json','preconnect-log.txt','preconnect-failure-log.txt','preconnect-server.json','preconnect-server-failure.json']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for name in ['network-cold-website-diagnostic-log.txt']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for name in ['page-recovery-host-results.json','page-recovery-script-results.json','local-draft-policy-desktop-results.json','local-draft-policy-android-results.json','default-environment-desktop-results.json','default-environment-android-results.json','download-resume-desktop-results.json','download-resume-android-results.json','download-recovery-host-results.json','network-core-host-results.json','network-diagnostics-host-results.json','upload-state-host-results.json']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for item in out.glob('upload-state-*.txt'):
    shutil.copy2(item,stage/item.name)
for name in ['ui-network-visual-fixture-desktop-host-results.json', 'ui-network-visual-fixture-android-host-results.json']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for name in ['chrome-network-state-desktop-host-results.json', 'chrome-network-state-android-host-results.json', 'compact-chrome-capture-desktop-host-results.json', 'compact-chrome-capture-android-host-results.json']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for pattern in ['photo-upload-results.json','photo-upload-*.png']:
    for item in out.glob(pattern):
        if item.is_file() and not item.is_symlink():shutil.copy2(item,stage/item.name)
for name in ('chrome-collapse-case-360-1.json','chrome-collapse-case-412-1.json','chrome-collapse-case-360-2.json'):
    item=out/name
    if item.exists() or item.is_symlink():
        assert item.is_file() and not item.is_symlink(),'Chrome collapse case evidence must be a regular file.'
        assert not (stage/name).is_symlink(),'Chrome collapse case destination must not be redirected.'
        shutil.copy2(item,stage/name)
copy_network_scope_evidence(out, stage)
for name in ['caret-document-observer-host-results.json','resource-observer-host-results.json','resource-pressure-host-results.json','resource-pressure-results.json','resource-pressure-runner-log.json','emulator-bootstrap-results.json','profile-host-results.json','identity-controller-host-results.json','deferred-browser-host-results.json','identity-bridge-host-results.json','environment-intent-host-results.json','gecko-proxy-route-host-results.json','environment-spec-results.json','environment-intent-results.json','gecko-identity-prototype-results.json','gecko-template-results.json','gecko-template-runner-log.json','environment-spec-runner-log.json','environment-intent-runner-log.json','gecko-identity-prototype-runner-log.json']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
for name in ['sdk-build-receipt.json','derived-sdk-verification.json','derived-sdk-input.json','caret-apk-build-receipt.json','gecko-performance-build-identity.json','installed-apk-read-performance-before.json','installed-apk-read-performance-after.json','editing-phase-environment.json']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
if (out/'ui-visual-capture-attempts.json').exists():shutil.copy2(out/'ui-visual-capture-attempts.json',stage/'ui-visual-capture-attempts.json')
for name in ['gecko-caret-compat-results.json','gecko-caret-compat-screen.png','gecko-caret-compat-failure-log.txt','gecko-caret-compat-failure-window.txt','gecko-caret-compat-failure-activity.txt','gecko-caret-compat-failure-screen.png','gecko-caret-compat-failure-ui.xml','installed-apk-definition-audit.json','preflight-failure.json','installed-apk-read-caret.json','caret-ime-environment.json']:
    if (out/'caret-compat'/name).exists():shutil.copy2(out/'caret-compat'/name,stage/name)
for pattern in ['environment-spec-*.txt','environment-intent-*.txt','gecko-identity-prototype-*.txt','gecko-template-*.txt','resource-pressure-*.txt']:
    for item in out.glob(pattern):shutil.copy2(item,stage/item.name)
for pattern in ['native-adb-setup-results.json','android-emulator-package-results.json','android-system-image-results.json','periodic-latency-*.json','periodic-latency-*.txt','extension-upgrade-*.json','extension-upgrade-*.txt','network-catalog-host-results.json','network-source-host-results.json','network-lineage-host-results.json','sealed-file-host-results.json','network-source-*.json','network-source-*.txt','network-source-*.png','network-source-*.xml','network-safe-idle-*.json','network-safe-idle-*.txt','network-safe-idle-*.png','network-safe-idle-*.xml','appearance-*.json','appearance-*.png','appearance-*.xml']:
    for item in out.glob(pattern):shutil.copy2(item,stage/item.name)
for pattern in ['network-settings-*.json', 'network-settings-*.txt', 'network-settings-*.png', 'network-settings-*.xml']:
    for item in out.glob(pattern):shutil.copy2(item,stage/item.name)
for name in ['environment-spec-results.json', 'environment-spec-failure-log.txt']:
    if (out/name).exists():shutil.copy2(out/name,stage/name)
dashboard_report = out / 'environment-dashboard-results.json'
if dashboard_report.exists() or dashboard_report.is_symlink():
    assert dashboard_report.is_file() and not dashboard_report.is_symlink(), 'Dashboard evidence must be a regular file.'
    destination = stage / dashboard_report.name
    assert not destination.is_symlink(), 'Dashboard evidence destination must not be redirected.'
    shutil.copy2(dashboard_report, destination)
if (out/'ui-visuals').exists():shutil.copytree(out/'ui-visuals',stage/'ui-visuals',dirs_exist_ok=True)
if (out/'official-sdk-verification.json').exists():shutil.copy2(out/'official-sdk-verification.json',stage/'official-sdk-verification.json')
sdk_receipt=root/'third-party/sdk/geckoview-157.0.1-official.json'
if sdk_receipt.exists():
    shutil.copy2(sdk_receipt,out/'official-sdk-input.json')
    shutil.copy2(sdk_receipt,stage/'official-sdk-input.json')
core_receipt=root/'third-party/patches/mihomo-v1.19.31-probe-build.json'
if core_receipt.exists():
    core=json.loads(core_receipt.read_text())
    core['sourceCommit']=source
    (out/'network-core-build.json').write_text(json.dumps(core,indent=2)+'\n')
    shutil.copy2(out/'network-core-build.json',stage/'network-core-build.json')
for screenshot in out.glob('reading-*.png'):
    shutil.copy2(screenshot, stage / screenshot.name)
for pattern in ['gecko-scroll-*.json','gecko-performance-failure-*.png','gecko-performance-failure-*.xml','gecko-performance-failure-*.txt']:
    for item in out.glob(pattern):shutil.copy2(item,stage/item.name)
for pattern in ['native-input-*.json', 'native-input-*.txt', 'native-input-*.log']:
    for item in out.glob(pattern):shutil.copy2(item,stage/item.name)
for pattern in ['network-latency-*.png','network-latency-*.xml']:
    for item in out.glob(pattern):shutil.copy2(item,stage/item.name)
for name in ('gecko-performance-capture-privacy.json', 'preconnect-capture-privacy.json'):
    if (out/name).exists():shutil.copy2(out/name,stage/name)
(stage / 'manifest.json').write_text(json.dumps(manifest, indent=2)+'\n')
prepare_source_route_stage(stage)
scan_public_diagnostics(stage)
branch = 'apk/gecko-integration-build-20261003'
env = dict(os.environ, GIT_INDEX_FILE=str(out/'public-index'), GIT_WORK_TREE=str(stage),
    GIT_AUTHOR_NAME='PocketChat build', GIT_AUTHOR_EMAIL='pocketchat@users.noreply.github.com',
    GIT_COMMITTER_NAME='PocketChat build', GIT_COMMITTER_EMAIL='pocketchat@users.noreply.github.com')
subprocess.run(['git','read-tree','--empty'], check=True, env=env)
subprocess.run(['git','add','-f','--',*[p.name for p in stage.iterdir()]], check=True, env=env)
tree = subprocess.check_output(['git','write-tree'], text=True, env=env).strip()
artifact_commit=push_tree(root=root, source=source, tree=tree, branch=branch, env=env,
                          message='Publish unsigned Gecko integration build and synthetic checks')
if 'chromiumFeatureChunks' in manifest:
    print('CHROMIUM_UNSIGNED_CI_ARTIFACT '+json.dumps(dict(commit=artifact_commit, sourceCommit=source,
          runId=manifest['runId'], runAttempt=manifest['runAttempt'], version=version)))
