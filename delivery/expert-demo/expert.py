"""Local-only demo tooling. This command never invokes a model or publishes grades."""
import argparse
import json
import subprocess as sp
from pathlib import Path
import filecmp

import checks
import report
import runtime as r
import video


def users():
    teacher = r.User('demoTeacher')
    teacher.student = r.User('demo19')
    return teacher


def prepare(api):
    video._history(r.FILES)
    for material in (report.FILENAME, '循环边界与函数返回值.mp4'):
        if not (r.FILES / material).is_file():
            raise ValueError('缺少原始附件 ' + material)
    for module in (report, video):
        with r.connect() as conn:
            result = module.prepare(conn, api, r.FILES)
            conn.commit()
            print(module.__name__, result.get('taskId'), '已就绪')


def verify(api):
    with r.connect() as conn:
        data = checks.verify(conn, api)
        data['report'] = report.prepare(conn, api, r.FILES, read_only=True)
        with conn.cursor() as cur:
            cur.execute('SELECT submit_file_url AS link FROM task_submission WHERE id=%s',
                        (data['report']['submissionId'],))
            pdf = cur.fetchone()['link']
    assets = api('GET', '/api/video-study', params={'classId': 700})['videos']
    item, = [v['asset'] for v in assets if v['asset']['key'] == data['video']['asset']]
    for name, link in [(report.FILENAME, pdf), ('循环边界与函数返回值.mp4', item['url'])]:
        local = (r.UPLOADS / link.removeprefix('/uploads/')).resolve()
        if not local.is_relative_to(r.UPLOADS) or not filecmp.cmp(local, r.FILES / name, shallow=False):
            raise ValueError('演示附件与原件不一致 ' + name)
    data['video']['revision'] = item['revision']
    with (r.LOCAL / 'verification.json').open('w', encoding='utf8') as out:
        json.dump(data, out, indent=2, ensure_ascii=False)
    print('测验、题库、班级薄弱点、报告、视频和相关性均已核验。')
    print('开场', data['opening']['score86'], data['opening']['loopAndFunction'])
    print('视频', data['video']['completion'], data['video']['average'], data['video']['pearson'])
    print('发布预检', '，'.join(data['report']['problems']))
    return data


def browser(names=(), visible=False):
    args = ['node', 'scenes.cjs', *(['--open'] if visible else []), *names]
    sp.run(args, cwd=r.HERE, input=r.key('demo').encode(), check=True)


def capture(label, metadata):
    dest = r.snapshot(label)
    if not (dest / 'demo.sql').stat().st_size or not any((dest / 'uploads').rglob('*.mp4')):
        raise RuntimeError('快照文件不完整')
    (dest / 'state.json').write_text(json.dumps(metadata, ensure_ascii=False, indent=2), encoding='utf8')
    (r.LOCAL / (label + '.txt')).write_text(dest.name, encoding='utf8')


def published(api):
    # No write endpoints. Only store phase two if the user has published this exact submission.
    with r.connect() as db:
        task, sid, _ = report._identify(db)
    tid = task['id']
    pre = r.LOCAL / 'backups' / (r.LOCAL / 'stage1-pending.txt').read_text(encoding='utf8')
    original = json.loads((pre / 'state.json').read_text(encoding='utf8'))['report']
    sub = original['submissionId']
    preview, = api('GET','/api/teacher/grades/publication',params={'taskIds':tid})
    if not preview['published'] or preview['pending'] or original['taskId'] != tid or original['studentId'] != sid:
        raise ValueError('本次报告尚未发布或与第一阶段不符，未保存第二阶段。')
    desk = api('GET', f'/api/grading/tasks/{tid}/items/{sub}')
    reviewed = desk.get('confirmed') or {}
    record = api.student('GET', f'/api/grading/tasks/{tid}/feedback')
    if (desk['state'] != 'PUBLISHED' or not record['published'] or not reviewed.get('share')
            or record.get('sourceId') != sub or record.get('score') is None
            or record['score'] != reviewed.get('score') or record['totalScore'] != 50
            or not record.get('comment') or record['comment'].strip() != (reviewed.get('comment') or '').strip()
            or not any(str(x).strip() for x in record.get('improvements') or [])):
        raise ValueError('请复核教师最终分、评语和已公开的改进建议。未保存第二阶段。')
    return {'taskId': tid, 'studentId': sid, 'submissionId': sub, 'published': True,
            'publishedAt':record['publishedAt'], 'matchesTeacher': True, 'hasImprovements': True}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['setup','start','check','open','paper','student','pending','published'])
    parser.add_argument('--zip', type=Path, help='原始素材包')
    parser.add_argument('--confirmed', action='store_true', help='本人已在页面确认并发布本次成绩')
    args = parser.parse_args()
    if args.zip:
        if args.action != 'setup':
            parser.error('--zip 仅供 setup 使用')
        r.extract(args.zip)
    if args.action == 'published' and not args.confirmed:
        parser.error('只在教师已实际确认并发布后使用 published --confirmed')
    first = not (r.DATA / 'auto.cnf').exists()
    r.mysql(install=args.action == 'setup')
    if args.action == 'setup':
        r.snapshot('seed' if first else 'before-prepare')
    r.services()
    if args.action == 'start':
        return
    if args.action == 'student':
        return browser(['student'], visible=True)
    if args.action in ('paper', 'open', 'check'):
        for name in ('ai-preview', 'ai-revise', 'ai-confirm'):
            response = r.http().options(f'{r.API}/api/papers/{name}', timeout=6, allow_redirects=False)
            if 'POST' not in response.headers.get('Allow', ''):
                raise RuntimeError(f'演示后端 18086 暂不支持 {name}，请用新版代码重启演示后端。')
    if args.action == 'paper':
        # The recording can resume after assessment without changing the report or reverting the database.
        return browser(['focus', 'bank', 'weak', 'student'], visible=True)
    api = users()
    if args.action == 'published':
        return capture('stage2-published', published(api))
    if args.action == 'setup':
        prepare(api)
    data = verify(api)
    if args.action == 'open':
        return browser(visible=True)
    if args.action in ('setup', 'check'):
        browser()
    if args.action in ('setup','pending'):
        capture('stage1-pending', data)


if __name__ == '__main__':
    main()
