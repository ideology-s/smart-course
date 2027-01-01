"""Isolated Windows runtime. No secrets in command arguments, frontend configuration or output."""
from pathlib import Path
from datetime import datetime
import json
import os
import secrets
import shutil
import socket
import subprocess as sp
import sys
import time
import zipfile

import pymysql
import requests
import win32crypt

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
LOCAL = HERE / '.local'
FILES = LOCAL / 'materials'
DATA = LOCAL / 'mysql'
UPLOADS = LOCAL / 'uploads'
MYSQL = Path(os.getenv('EXPERT_MYSQL_BIN', r'C:\Program Files\MySQL\MySQL Server 8.0\bin'))
DB = 'smart_course_expert_demo'
HOST = '127.0.0.1'
API = 'http://127.0.0.1:18086'
WEB = 'http://127.0.0.1:5186'
PORT = 13386
LOCAL.mkdir(exist_ok=True)
sys.path.insert(0, str(ROOT / 'delivery/database'))


def extract(source):
    FILES.mkdir(exist_ok=True)
    with zipfile.ZipFile(source) as archive:
        for name in ['学生对照.csv', '观看区间.csv', 'Python数据清洗实验报告.pdf', '循环边界与函数返回值.mp4']:
            entries = [i for i in archive.infolist() if Path(i.filename).name == name]
            if len(entries) != 1 or entries[0].file_size > 100_000_000:
                raise ValueError('请核对原始素材 ' + name)
            data = archive.read(entries[0])
            dest = FILES / name
            if dest.exists() and dest.read_bytes() != data:
                raise ValueError('已有不同的演示素材，停止覆盖 ' + name)
            dest.write_bytes(data)


def key(name, create=False):
    path = LOCAL / (name + '.dpapi')
    if not path.exists():
        if not create:
            raise RuntimeError('缺少本机受保护的演示凭据，不能接管已有服务')
        with path.open('xb') as fp:
            fp.write(win32crypt.CryptProtectData(secrets.token_urlsafe(24).encode(), name, None, None, None, 0))
    return win32crypt.CryptUnprotectData(path.read_bytes(), None, None, None, 0)[1].decode()


def running(port):
    try:
        with socket.create_connection((HOST, port), timeout=1):
            return True
    except OSError:
        return False


def spawn(name, args, cwd=LOCAL, **env):
    with (LOCAL / (name + '.log')).open('ab') as log:
        return sp.Popen(args, cwd=cwd, env={**os.environ, **env}, stdin=sp.DEVNULL,
                        stdout=log, stderr=sp.STDOUT, creationflags=sp.CREATE_NO_WINDOW)


def wait(child, port, name, timeout=120):
    for _ in range(timeout * 2):
        if child.poll() is not None:
            break
        if running(port):
            return
        time.sleep(.5)
    raise RuntimeError(f'{name} 未启动，请检查 .local/{name}.log')


def connect(seed=False, fresh=False):
    db = pymysql.connect(host=HOST, port=PORT, user='root', password='' if fresh else key('db'),
                         charset='utf8mb4', autocommit=False, connect_timeout=5,
                         database=None if seed else DB,
                         cursorclass=pymysql.cursors.Cursor if seed else pymysql.cursors.DictCursor)
    with db.cursor() as cur:
        cur.execute('SELECT @@datadir as dir, @@port as port')
        row = cur.fetchone()
        directory, port = row if seed else (row['dir'], row['port'])
        if Path(directory).resolve() != DATA.resolve() or port != PORT:
            db.close()
            raise RuntimeError('数据库路径或端口不符，停止')
    return db


def mysql(install=False, restore=None):
    server = str(MYSQL / 'mysqld.exe')
    args = [server, '--no-defaults', '--datadir=' + DATA.as_posix(), '--console']
    fresh = not (DATA / 'auto.cnf').exists()
    if restore and (not fresh or DATA.exists() or running(PORT) or UPLOADS.exists()):
        raise RuntimeError('复原只允许在全新副本和空闲端口上执行')
    if fresh:
        if not install or running(PORT) or DATA.exists():
            raise RuntimeError('需要空闲的演示端口和全新的独立目录，首次请用 setup')
        key('db', True)
        key('demo', True)
        init = spawn('mysql', args + ['--initialize-insecure'])
        if init.wait(120):
            raise RuntimeError('初始化未完成，请检查 .local/mysql.log')
    if not running(PORT):
        proc = spawn('mysql', args + ['--port=' + str(PORT), '--bind-address=' + HOST,
                     '--mysqlx=OFF', '--default-time-zone=+08:00', '--skip-log-bin',
                     '--secure-file-priv=NULL', '--local-infile=0'])
        wait(proc, PORT, 'mysql')
    with connect(seed=True, fresh=fresh) as db, db.cursor() as c:
        if fresh:
            c.execute("ALTER USER 'root'@'localhost' IDENTIFIED BY %s", (key('db'),))
        if install and fresh:
            c.execute('CREATE DATABASE IF NOT EXISTS ' + DB + ' CHARACTER SET utf8mb4')
        db.select_db(DB)
        c.execute('SHOW TABLES')
        if install and fresh:
            if c.fetchall():
                raise RuntimeError('仅允许初始化独立空库')
            if restore:
                restore(db)
            else:
                from init import initialize
                initialize(db, demo=True, password=key('demo'))
        c.execute("SELECT id FROM user WHERE username='demoTeacher' AND user_type='TEACHER'")
        if c.fetchone() != (41001,):
            raise RuntimeError('演示教师身份不匹配')
        if fresh:
            c.execute("CREATE USER 'expert_app'@'localhost' IDENTIFIED BY %s", (key('app', True),))
            c.execute('GRANT SELECT, INSERT, UPDATE, DELETE ON ' + DB + ".* TO 'expert_app'@'localhost'")
    print('演示库就绪', DB, PORT, flush=True)


def http():
    client = requests.Session()
    client.trust_env = False
    return client


class User:
    def __init__(self, name, base=API):
        self.base = base
        self.client = http()
        auth = self('POST', '/api/auth/login', json={'username': name, 'password': key('demo')})
        self.info = auth['user']
        expected = {'demoTeacher': 41001, 'demo19': 700019}
        if self.info['id'] != expected[name] or self.info['username'] != name:
            raise RuntimeError('模拟账号与演示课不匹配')
        self.client.headers.update(Authorization='Bearer ' + auth['token'])

    def __call__(self, method, path, **kwargs):
        if not path.startswith('/api/'):
            raise ValueError('仅限本机项目 API')
        res = self.client.request(method, self.base + path, allow_redirects=False, timeout=60, **kwargs)
        if res.status_code == 204:
            return None
        if not res.headers.get('Content-Type', '').startswith('application/json'):
            raise RuntimeError(f'{method} {path} HTTP {res.status_code}')
        answer = res.json()
        if not res.ok or answer.get('code') not in [200, 0]:
            raise RuntimeError(f'{method} {path} HTTP {res.status_code} ' + str(answer.get('message') or '')[:120])
        return answer.get('data')


def services():
    if not running(18086):
        java = os.getenv('EXPERT_JAVA_HOME', r'C:\Program Files\Java\jdk-21')
        UPLOADS.mkdir(exist_ok=True)
        child = spawn('spring', [shutil.which('pwsh.exe') or 'powershell.exe', '-NoProfile',
                      '-NonInteractive', '-File', r'.\scripts\Dify.ps1', '-Mode', 'Start'],
                      cwd=ROOT / 'backend', JAVA_HOME=java, MAVEN_ARGS='-o',
                      SMART_COURSE_DB_URL=f'jdbc:mysql://{HOST}:{PORT}/{DB}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai&characterEncoding=utf8',
                      SMART_COURSE_DB_USERNAME='expert_app', SMART_COURSE_DB_PASSWORD=key('app'),
                      SMART_COURSE_DDL='validate', SMART_COURSE_MAIL_ENABLED='false',
                      SMART_COURSE_CATALOG_EDITORS='41001', SERVER_ADDRESS=HOST, SERVER_PORT='18086',
                      FILE_UPLOAD_DIR=UPLOADS.as_posix(), SPRING_APPLICATION_JSON=json.dumps({
                          'file.upload-dir': UPLOADS.as_posix(), 'server.address': HOST, 'server.port': 18086}))
        wait(child, 18086, 'spring', 180)
    User('demoTeacher')
    if not running(5186):
        child = spawn('vite', ['node', str(HERE / 'serve.cjs')], cwd=ROOT / 'frontend')
        wait(child, 5186, 'vite')
    User('demo19', WEB)
    print('演示前后端已验证', WEB, API, flush=True)


def snapshot(label):
    with connect() as db:
        db.rollback()
    dest = LOCAL / 'backups' / (datetime.now().strftime('%Y%m%d-%H%M%S-%f') + '-' + label)
    dest.mkdir(parents=True)
    with (dest / 'demo.sql').open('xb') as out:
        sp.run([str(MYSQL / 'mysqldump.exe'), '--no-defaults', '--host=' + HOST, '--port=' + str(PORT),
                '--user=root', '--single-transaction', '--no-tablespaces', '--set-gtid-purged=OFF',
                '--skip-add-drop-table', '--hex-blob', '--default-character-set=utf8mb4', DB],
               env={**os.environ, 'MYSQL_PWD': key('db')}, stdout=out, check=True)
    if UPLOADS.is_dir():
        shutil.copytree(UPLOADS, dest / 'uploads')
    print('本机备份', dest.name)
    return dest
