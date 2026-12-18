#!/usr/bin/env python3
"""Exercise shipped schema/query SQL in Python SQLite, not Android/provider APIs."""
from pathlib import Path
import json
import re
import sqlite3
import tempfile

root=Path(__file__).resolve().parents[1]
source=(root/'app/src/main/java/im/rey/kuma/privateplayer/LibraryIndex.java').read_text()
schema=re.findall(r'd\.execSQL\("(CREATE [^"]+)"\)',source)
due=re.search(r'return query\("(SELECT root,uri,name,parent,attempted,checked,complete FROM dirs WHERE [^"]+)"',source).group(1)
cleanup=re.search(r'd\.execSQL\("(DELETE FROM videos WHERE NOT EXISTS[^"]+)"',source).group(1)
checks={}
with tempfile.TemporaryDirectory(prefix='kuma-index-sql-') as temporary:
    path=Path(temporary)/'private-index.db'
    database=sqlite3.connect(path)
    for statement in schema:database.execute(statement)
    checks['shipped_schema_creates_all_tables']=set(x[0] for x in database.execute("SELECT name FROM sqlite_master WHERE type='table'"))=={'roots','dirs','videos','sidecars'}
    for r in ('A','B'):database.execute('INSERT INTO roots VALUES(?)',(r,))
    for r,uri,parent,attempt in [('A','rootA',None,100),('A','childA','rootA',0),('B','rootB',None,200)]:
        database.execute('INSERT INTO dirs(root,uri,name,parent,attempted,complete) VALUES(?,?,?,?,?,1)',(r,uri,uri,parent,attempt))
    for r,uri,parent in [('A','videoA','childA'),('B','videoB','rootB'),('A','orphan','missing')]:
        database.execute('INSERT INTO videos VALUES(?,?,?,?,?,?,?)',(r,uri,uri,parent,parent,123,456))
    database.commit();database.close();database=sqlite3.connect(path)
    checks['cache_persists_after_connection_restart']=database.execute('SELECT COUNT(*) FROM videos').fetchone()[0]==3
    checks['root_parent_is_null_not_self']=database.execute('SELECT parent FROM dirs WHERE uri=?',('rootA',)).fetchone()[0] is None
    checks['oldest_attempt_first']=database.execute(due,(150,2)).fetchall()[0][1]=='childA'
    database.execute('UPDATE dirs SET attempted=400,complete=0 WHERE uri=?',('childA',))
    checks['recent_failed_attempt_does_not_starve_other_folders']=[x[1] for x in database.execute(due,(250,4))]==['rootA','rootB']
    database.execute(cleanup)
    checks['qualified_cleanup_removes_only_orphan']=set(x[0] for x in database.execute('SELECT uri FROM videos'))=={'videoA','videoB'}
    database.execute('DELETE FROM videos WHERE root=? AND parent=?',('A','childA'))
    database.execute('DELETE FROM dirs WHERE root=? AND uri=?',('A','childA'))
    checks['scoped_prune_preserves_other_root']=database.execute('SELECT uri FROM videos').fetchall()==[('videoB',)]
    for table in ('roots','dirs','videos','sidecars'):database.execute(f'DELETE FROM {table} WHERE root=?',('A',))
    checks['root_removal_keeps_other_root']=database.execute('SELECT root FROM roots').fetchall()==[('B',)] and database.execute('SELECT uri FROM videos').fetchall()==[('videoB',)]
    database.close()
result={'coverage':'Python SQLite schema/query smoke checks; not Android database/provider execution','checks':checks,'passed':all(checks.values())}
print(json.dumps(result,indent=2))
raise SystemExit(0 if result['passed'] else 1)
