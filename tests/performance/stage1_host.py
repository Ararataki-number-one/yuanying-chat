"""Offline Stage 1 evidence. Run from the repository root with JAVA_HOME and ANDROID_HOME."""
import csv
import json
import os
from pathlib import Path
import statistics
import subprocess
import sys
import tempfile
import sqlite3
import time

ROOT = Path(__file__).resolve().parents[2]
MAIN = ROOT / 'app/src/main/java/local/pocketchat'
BASE = '797fb17f'


def report(directory):
    path = Path(directory)
    metrics = json.loads((path / 'release/app-module.json').read_text(encoding='utf-8'))
    with (path / 'app-composables.csv').open(encoding='utf-8-sig') as f:
        entries = list(csv.DictReader(f))
    named = [r['package'].removeprefix('local.pocketchat.') for r in entries]
    # renderPage has two overloads (downloads and extensions). Include both hub branches.
    owners = ('HomeWorkbenchScreen', 'DownloadsComposeScreen', 'ExtensionsComposeScreen',
              'NetworkComposeScreen', 'NetworkNodePicker', 'NetworkNodeList', 'SettingsComposeScreen',
              'BrowserChromeCompose', 'RollCallComposeSheet', 'RollCallMapPickerSheet', 'DeviceLinkComposeSheets',
              'QuickFilterStrip', 'QuickChip', 'VirtualizedDownloadRow', 'renderPage', 'RenderPage',
              'FilterChip', 'FlClashAction', 'NodeViewModeToggle', 'NodeScrollEdge', 'BrowserEmblem')
    core = [i for i, name in enumerate(named) if name.split('.')[0] in owners]
    failed = [i for i, row in enumerate(entries) if row['skippable'] != '1']
    unstable = [line.split()[2].removeprefix('local.pocketchat.') for line in
                (path / 'app-classes.txt').read_text(encoding='utf-8').splitlines()
                if line.startswith('unstable class ')]
    print(path.name, {k: metrics[k] for k in ('skippableComposables', 'totalComposables',
          'knownUnstableArguments', 'inferredUnstableClasses', 'effectivelyStableClasses')})
    print('Named', len(entries) - len(failed), '/', len(entries),
          'core', len(set(core) - set(failed)), '/', len(core))
    print('Core non-skippable', [named[i] for i in failed if i in core])
    print('All non-skippable', [named[i].split('.')[-1] for i in failed])
    print('Unstable classes', unstable)


def startup_queries():
    # Fixed synthetic catalog with 256 unrelated favorites. Measures SQL work only.
    db = sqlite3.connect(':memory:')
    db.execute('CREATE TABLE app_settings(name TEXT PRIMARY KEY, value TEXT NOT NULL)')
    keys = ('brandSeen', 'startupLanding', 'startupDirect')
    db.executemany('INSERT INTO app_settings VALUES (?,?)', zip(keys, ('true', 'list', 'false')))
    db.executemany('INSERT INTO app_settings VALUES (?,?)',
                   [('networkNodeFav_' + str(i), 'x' * 1024) for i in range(256)])

    def before():
        seen = db.execute('SELECT value FROM app_settings WHERE name=?', keys[:1]).fetchone()
        db.execute('INSERT OR REPLACE INTO app_settings VALUES (?,?)', (keys[0], seen[0]))
        return dict(db.execute('SELECT name,value FROM app_settings'))

    def after():
        return dict(db.execute('SELECT name,value FROM app_settings WHERE name IN (?,?,?)', keys))

    assert {k: before()[k] for k in keys} == after()
    for fn in (before, after):
        for _ in range(100):
            fn()
        durations = []
        for _ in range(7):
            start = time.perf_counter_ns()
            for _ in range(500):
                fn()
            durations.append((time.perf_counter_ns() - start) / 500_000)
        print('SQLite', sqlite3.sqlite_version, fn.__name__, len(fn()), 'rows',
              round(statistics.median(durations), 2), 'us/op')
    db.close()


def roll_call():
    # The Android jar is for unused notification/JobInfo symbols. Only the scheduler and
    # storage are fakes. Compile both versions of the full production scheduler unchanged.
    java = Path(os.environ['JAVA_HOME']) / 'bin'
    android = Path(os.environ['ANDROID_HOME']) / 'platforms/android-37.2/android.jar'
    jar = ROOT / 'work/profile-host/android-json.jar'
    files = {
        'Context.java': """package android.content;
            public class Context {
                public Context getApplicationContext(){return this;}
                public int checkSelfPermission(String key){return -1;}
                public <T> T getSystemService(Class<T> cls){
                    return cls.cast(new android.app.job.JobScheduler());
                }
            }""",
        'JobScheduler.java': """package android.app.job;
            public class JobScheduler {
                public static int pending=49701, cancelled, scheduled;
                public void cancel(int id) {
                    if(id!=49701)throw new AssertionError("wrong job");
                    pending=0;
                    cancelled++;
                }
                public int schedule(JobInfo info){scheduled++;return 1;}
            }""",
        'Check.java': """package local.pocketchat;
            import android.app.job.JobScheduler;
            class WindowHomeActivity {}
            class AppUpdateJob {}
            class RollCallStore {
                static int reads;
                static RollCallModel.Config loadConfig(android.content.Context c){
                    return RollCallModel.Config.defaults();
                }
                static RollCallModel.RuntimeState loadState(android.content.Context c){
                    reads++;return null;
                }
            }
            public class Check {
                public static void main(String[] args){
                    RollCallScheduler.reschedule(new android.content.Context());
                    System.out.println(args[0]+" disabled: cancelled="+JobScheduler.cancelled
                        +" scheduled="+JobScheduler.scheduled+" state reads="+RollCallStore.reads);
                    if(JobScheduler.pending!=0||JobScheduler.cancelled!=1||JobScheduler.scheduled!=0
                        || (args[0].equals("working") && RollCallStore.reads!=0))throw new AssertionError();
                }
            }""",
    }
    for version in (BASE, 'working'):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            for name, body in files.items():
                (out / name).write_text(body, encoding='utf-8')
            source = MAIN / 'RollCallScheduler.java'
            if version == BASE:
                data = subprocess.check_output(['git', 'show', BASE + ':' + source.relative_to(ROOT).as_posix()], cwd=ROOT)
                (out / source.name).write_bytes(data)
            else:
                (out / source.name).write_bytes(source.read_bytes())
            cp = os.pathsep.join(map(str, [out, jar, android]))
            subprocess.run([java / 'javac', '-encoding', 'UTF-8', '-cp', cp, '-d', out,
                            *out.glob('*.java'), *(MAIN / (name + '.java') for name in
                            ('J', 'RollCallClient', 'RollCallCrypto', 'RollCallModel'))], check=True)
            subprocess.run([java / 'java', '-cp', cp, 'local.pocketchat.Check', version], check=True)


def hex_benchmark():
    java = Path(os.environ['JAVA_HOME']) / 'bin'
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run([java / 'javac', '-encoding', 'UTF-8', '-d', tmp,
                        *(MAIN / (name + '.java') for name in
                          ('PeerAccess', 'PeerDownloads', 'Sha256', 'BlobTicketRegistry', 'DownloadFileFormat')),
                        ROOT / 'tests/browser-runtime/Stage1PeerTest.java'], check=True)
        subprocess.run([java / 'java', '-Xms128m', '-Xmx128m', '-cp', tmp,
                        'local.pocketchat.Stage1PeerTest', '--hex-benchmark'], check=True)


if __name__ == '__main__':
    for directory in sys.argv[1:]:
        report(directory)
    startup_queries()
    roll_call()
    hex_benchmark()
