"""Rehearsal only. Import a local stage into a separate, never-used project copy."""
import argparse
import json
from pathlib import Path
import secrets
import os
import subprocess as sp
import shutil
import bcrypt
import runtime as r


def restore(stage):
    stage = stage.resolve(strict=True)
    state = json.loads((stage / 'state.json').read_text(encoding='utf8'))
    pending = stage.name.endswith('-stage1-pending') and state.get('report', {}).get('state') == 'PENDING'
    published = stage.name.endswith('-stage2-published') and state.get('matchesTeacher') is True
    if not (pending or published) or not (stage / 'demo.sql').is_file():
        raise ValueError('并非本机的演示快照')
    if (r.LOCAL / 'demo.dpapi').exists() or (r.LOCAL / 'backups').exists():
        raise ValueError('只可在全新的演示副本上复原')
    if not (stage / 'uploads').is_dir() or not (r.FILES / '观看区间.csv').is_file():
        raise ValueError('缺少快照附件或新副本的原始素材')

    def load(db):
        # The local dump is restored by a temporary account scoped to the new schema.
        tmp = secrets.token_urlsafe(24)
        with db.cursor() as cur:
            cur.execute("CREATE USER 'expert_load'@'localhost' IDENTIFIED BY %s", (tmp,))
            try:
                cur.execute('GRANT CREATE, SELECT, INSERT, ALTER, LOCK TABLES, REFERENCES ON ' +
                            r.DB + ".* TO 'expert_load'@'localhost'")
                with (stage / 'demo.sql').open('rb') as src:
                    sp.run([str(r.MYSQL / 'mysql.exe'), '--no-defaults', '--binary-mode', '--local-infile=0',
                            '--default-character-set=utf8mb4', '--host=' + r.HOST, '--port=' + str(r.PORT),
                            '--user=expert_load', r.DB], stdin=src, check=True, env={**os.environ, 'MYSQL_PWD': tmp})
            finally:
                cur.execute("DROP USER 'expert_load'@'localhost'")
            cur.execute('SELECT id,username FROM user ORDER BY id')
            names = json.loads((r.ROOT / 'delivery/database/accounts.json').read_text(encoding='utf8'))
            if list(cur.fetchall()) != sorted((uid, name) for uid, name, *_ in names):
                raise ValueError('仅支持仓库随附的模拟账号')
            cur.execute('UPDATE user SET password_hash=%s', (bcrypt.hashpw(r.key('demo').encode(), bcrypt.gensalt()),))
            db.commit()
        shutil.copytree(stage / 'uploads', r.UPLOADS)

    r.mysql(install=True, restore=load)
    print('快照已在新副本中复原。执行 expert.py', 'open' if pending else 'student')


if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('stage', type=Path, help='仅使用自己保存在本机的受信任阶段目录')
    restore(cli.parse_args().stage)
