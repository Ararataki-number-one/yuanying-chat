"""Invert only the reviewed workspace UI bytes for historical scope comparisons."""
import hashlib
import json
from pathlib import Path

MANIFEST_SHA = '8e2b8426314f2677702546d9918d959f108d89109532c9ec4702365d74a3a4a4'
DIALOGS_SHA = 'e6170989ae201d46b88573f8a903b80e3cfa2baced66c1d8afda476d29d51937'
CHROMIUM_DIALOG_FILE_SHA = '8dad48f6929e978478bdb2e9f781a39776e146502d75104ed1372a1230808758'
CHROMIUM_FOLDER_SHA = '22ad60c5bfa1be9432107025b82e272e92fb8b1ed0856a7466e76e63d1650ee5'
CHROMIUM_PROJECTED_FILE_SHA = '3aeca3946fcf97be672183db6a32c9e35bd81dc433a009fd00add4c239923c0f'


def prior_dialogs(text, member):
    """Project only five reviewed secondary dialogs for the historical byte guard."""
    if 'ReferenceUi.modalChoice(' not in text:
        return text
    raw = Path(__file__).with_name('round3-download-dialogs.json').read_bytes()
    assert hashlib.sha256(raw).hexdigest() == DIALOGS_SHA, 'Round 3 dialog declaration changed'
    approved = json.loads(raw)
    current_sha = hashlib.sha256(text.encode()).hexdigest()
    chromium = current_sha == CHROMIUM_DIALOG_FILE_SHA
    assert chromium or current_sha == approved['currentFileSha256'], 'Unreviewed download source bytes'
    for signature, edit in approved['methods'].items():
        assert text.count(signature) == 1, 'Missing or duplicate Round 3 dialog: ' + signature
        actual = member(text, signature)
        expected = CHROMIUM_FOLDER_SHA if chromium and signature == 'static AlertDialog folder(Activity a)' else edit['round3Sha256']
        assert hashlib.sha256(actual.encode()).hexdigest() == expected, 'Unreviewed dialog change: ' + signature
        prior = edit['priorBody']
        assert hashlib.sha256(prior.encode()).hexdigest() == edit['priorSha256']
        text = text.replace(actual, prior, 1)
    projected = CHROMIUM_PROJECTED_FILE_SHA if chromium else approved['previousFileSha256']
    assert hashlib.sha256(text.encode()).hexdigest() == projected, 'Unexpected bytes outside the five dialogs'
    return text


def manifest():
    raw = Path(__file__).with_name('reviewed-workspace-ui-inverse.json').read_bytes()
    assert hashlib.sha256(raw).hexdigest() == MANIFEST_SHA, 'Reviewed46 bounded edit workspace UI manifest bytes changed'
    return json.loads(raw)


def present(text, name='DesignDownloads.java'):
    return name == 'DesignDownloads.java' and any(marker in text for marker in (
        'DownloadWorkspaceStyle', 'stateLabel', 'downloadToolsExpanded'))


def invert(text, name, member):
    if not present(text, name):
        return text
    text = prior_dialogs(text, member)
    approved = manifest()
    # Execution hosts extract from the original current source, never this
    # historical projection. Validate current methods before removing UI bytes.
    for needle, digest in approved['currentMethodSha256'].items():
        assert hashlib.sha256(member(text, needle).encode()).hexdigest() == digest, 'Reviewed46 bounded edit current tested method drift: workspace UI ' + needle
    for edit in reversed(approved['edits']):
        before, after = edit['before'], edit['after']
        assert hashlib.sha256(before.encode()).hexdigest() == edit['beforeSha256'] and hashlib.sha256(after.encode()).hexdigest() == edit['afterSha256'], 'Reviewed46 bounded edit workspace UI digest changed'
        assert text.count(after) == 1, 'Reviewed46 bounded edit workspace UI must occur exactly once'
        text = text.replace(after, before, 1)
    for needle, digest in approved['priorMethodSha256'].items():
        assert hashlib.sha256(member(text, needle).encode()).hexdigest() == digest, 'Reviewed46 bounded edit workspace UI prior method mismatch: ' + needle
    # Unknown bytes outside these exact edits remain for the original four
    # whole-file guards. Do not replace the entire file with a stored snapshot.
    return text
