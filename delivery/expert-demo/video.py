"""Import the expert demonstration's original MP4 and playback history.

Use a dedicated, uncommitted DictCursor connection to the isolated demo and the
teacher API of that same instance. The caller commits or rolls back SQL. Resource
and marker API calls commit independently and can be retried after a failure.
"""
import csv
import json
from collections import defaultdict
from datetime import datetime
from decimal import Decimal
from uuid import NAMESPACE_URL, uuid5


CLASS = "Python 数据分析 · 演示 01 班"
TITLE = "Python 微课 · 循环边界与函数返回值"
TASK = "课前视频 · 循环与函数"
EXAMS = ("控制结构随堂测验", "数据分析综合测验")


def _check(ok, message):
    if not ok:
        raise ValueError(message)


def _csv(path):
    with path.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def _history(materials):
    roster = _csv(materials / "学生对照.csv")
    demo = {row["demo"]: row for row in roster}
    _check(len(roster) == 30 and set(demo) == {f"demo{i:02}" for i in range(1, 31)},
           "学生对照表缺少演示账号或含重复账号")
    spans = _csv(materials / "观看区间.csv")
    groups = defaultdict(list)
    by_student = defaultdict(list)
    for row in spans:
        name, session = row["demo"], row["session"]
        a, b, began, ended = (int(row[k]) for k in ("from_ms", "to_ms", "began_ms", "ended_ms"))
        speed = float(row["speed"])
        _check(name in demo and session and 0 <= a < b <= 240000
               and 0 < began < ended and 0 < speed <= 4, "观看区间格式不正确")
        groups[name, session].append((a, b, began, ended, speed))
        by_student[name].append((a, b))
    _check(len(groups) == 103 and len(spans) == 735, "会话或观看区间数量与附件不符")
    completed = {}
    for name, student in demo.items():
        # Count unique coverage for validation only. All repeats stay in groups.
        covered = end = 0
        for a, b in sorted(by_student[name]):
            covered += max(0, b - max(end, a))
            end = max(end, b)
        stamp = student["视频任务完成时间_上海"].strip()
        _check(bool(stamp) == (covered >= 216000), f"{name} 完成时间与覆盖率不一致")
        if stamp:
            # DATETIME holds local Shanghai time. Playback timestamps stay Unix ms.
            completed[name] = datetime.fromisoformat(stamp)
    return demo, groups, completed


def _context(cur, demo):
    cur.execute("SELECT DATABASE() AS db")
    _check(cur.fetchone()["db"] == "smart_course_expert_demo", "仅允许在独立专家演示库中导入")
    cur.execute("""SELECT t.id,t.course_id,t.teacher_id FROM teaching_class t
                   JOIN `user` u ON u.id=t.teacher_id AND u.deleted=0
                   JOIN course c ON c.id=t.course_id AND c.deleted=0
                   WHERE t.class_name=%s AND t.deleted=0 AND u.username='demoTeacher'
                   AND c.course_name='Python编程与数据分析基础'""", (CLASS,))
    _check(cur.rowcount == 1, "找不到唯一的演示教学班")
    section = cur.fetchone()
    cid = section["id"]
    cur.execute("""SELECT u.username,u.id FROM class_student s
                   JOIN `user` u ON u.id=s.student_id AND u.deleted=0
                   WHERE s.class_id=%s AND s.deleted=0 AND s.status='ACTIVE'""", (cid,))
    users = {row["username"]: row["id"] for row in cur.fetchall()}
    _check(cur.rowcount == 30 and users.keys() == demo.keys(), "班级成员和学生对照表不一致")
    for exam in EXAMS:
        cur.execute("""SELECT g.student_id,g.score,g.outcome FROM grade_item g
                       JOIN learning_task t ON t.id=g.task_id AND t.class_id=g.class_id
                       WHERE g.class_id=%s AND t.task_title=%s AND t.task_type='EXAM'
                       AND t.deleted=0 AND g.published_at IS NOT NULL""", (cid, exam))
        grades = {g["student_id"]: (g["score"], g["outcome"]) for g in cur.fetchall()}
        expected = {users[n]: (Decimal(r[exam + "_得分"]), r[exam + "_状态"]) for n, r in demo.items()}
        _check(cur.rowcount == len(expected) and grades == expected, f"{exam} 成绩与对照表不符")
    cur.execute("""SELECT id,node_name,catalog_node_id FROM knowledge_node
                   WHERE formal_course_id=%s AND deleted=0 AND status='CONFIRMED'
                   AND node_name IN ('range函数','返回值')""", (section["course_id"],))
    topics = {r["node_name"]: r for r in cur.fetchall()}
    _check(cur.rowcount == len(topics) == 2, "循环、函数知识点不完整")
    return section, users, topics["range函数"]["catalog_node_id"], [topics[k]["id"] for k in ("range函数", "返回值")]


def _resource(cur, api, video, section, chapter, nodes):
    cid = section["id"]
    params = {"classId": cid}

    def overview():
        data = api("GET", "/api/video-study", params=params)
        _check(data["classId"] == cid and data["className"] == CLASS and data["people"] == 30,
               "视频接口与演示班级不一致")
        return [v["asset"] for v in data["videos"] if v["asset"]["title"] == TITLE]

    assets = overview()
    cur.execute("""SELECT id,file_size,uploader_id FROM course_resource
                   WHERE class_id=%s AND deleted=0 AND resource_title=%s AND resource_type='VIDEO'""",
                (cid, TITLE))
    _check(cur.rowcount == len(assets) <= 1, "视频同名或接口与数据库不一致")
    if assets:
        row = cur.fetchone()
        _check(row["file_size"] == video.stat().st_size and row["uploader_id"] == section["teacher_id"],
               "已有同名视频与附件或上传人不符")
        resource_id = row["id"]
    else:
        data = dict(params, catalogNodeId=chapter, uploaderId=section["teacher_id"],
                    resourceTitle=TITLE, resourceType="VIDEO", durationSeconds=240,
                    knowledgeNodeIds=nodes, downloadEnabled="false")
        with video.open("rb") as f:
            uploaded = api("POST", "/api/resources", data=data, files={"file": (video.name, f, "video/mp4")})
        resource_id = uploaded["id"]
        assets = overview()
    _check(len(assets) == 1, "未查到已上传的微课")
    asset = assets[0]
    _check(asset["key"] == f"RESOURCE:{resource_id}" and asset["duration"] == 240
           and asset["revision"] and {n["id"] for n in asset["nodes"]} >= set(nodes), "资源绑定或时长不一致")
    for index, node in enumerate(nodes):
        begin, end = 120 * index, 120 * (index + 1)
        if not any((m["nodeId"], m["start"], m["end"]) == (node, begin, end) for m in asset["markers"]):
            asset["markers"] = api("PUT", "/api/video-study/markers", params=params, json={
                "asset": asset["key"], "revision": asset["revision"], "nodeId": node, "start": begin, "end": end,
            })
    return resource_id, asset


def _task(cur, section, chapter, nodes, resource_id):
    cid = section["id"]
    cur.execute("""SELECT id,creator_id,resource_ids_json,knowledge_node_ids_json,task_type,status,video_threshold
                   FROM learning_task WHERE class_id=%s AND task_title=%s AND deleted=0""", (cid, TASK))
    if cur.rowcount:
        row = cur.fetchone()
        _check(cur.rowcount == 1 and row["creator_id"] == section["teacher_id"] and row["task_type"] == "VIDEO"
               and row["status"] == "PUBLISHED" and row["video_threshold"] == 90
               and json.loads(row["resource_ids_json"] or "[]") == [resource_id]
               and set(json.loads(row["knowledge_node_ids_json"] or "[]")) >= set(nodes),
               "已有同名任务与演示视频不一致，未覆盖")
        return row["id"]
    cur.execute("SELECT id FROM learning_task WHERE id=71022")
    task_id = None if cur.fetchone() else 71022
    cur.execute("""INSERT INTO learning_task
                   (id,created_at,updated_at,deleted,allow_late_submit,catalog_node_id,class_id,creator_id,
                    deadline_at,description,knowledge_node_ids_json,resource_ids_json,score_component,start_at,
                    status,submit_method,task_title,task_type,total_score,video_threshold)
                   VALUES (%s,'2026-09-14 08:00:00','2026-09-14 08:00:00',0,1,%s,%s,%s,
                    '2027-02-10 23:59:59',%s,%s,%s,'','2026-09-14 08:00:00',
                    'PUBLISHED','观看进度自动记录',%s,'VIDEO',0,90)""",
                (task_id, chapter, cid, section["teacher_id"], "观看微课，理解循环边界与函数返回值。",
                 json.dumps(nodes), json.dumps([resource_id]), TASK))
    return task_id or cur.lastrowid


def _records(cur, cid, task_id, asset, users, groups, completed):
    key, rev = asset["key"], asset["revision"]
    sessions, events = [], []
    for (name, group), parts in groups.items():
        # Stable local UUIDs allow retries without reusing the CSV's temporary session labels.
        session = uuid5(NAMESPACE_URL, f"expert-demo/{cid}/{key}/{rev}/{users[name]}/{group}")
        last = max(parts, key=lambda p: p[3])
        sessions.append((str(session), cid, users[name], task_id, key, rev, min(p[2] for p in parts), last[3], last[1]))
        for index, part in enumerate(parts):
            events.append((cid, users[name], key, rev, str(session), str(uuid5(session, str(index))), *part))
    cur.execute("""SELECT id FROM video_study_session
                   WHERE class_id=%s AND asset=%s AND revision=%s AND task_id=%s""", (cid, key, rev, task_id))
    previous = {s["id"] for s in cur.fetchall()}
    new = [s for s in sessions if s[0] not in previous]
    _check(not previous or len(new) < len(sessions), "已有其他来源的观看记录，避免重复导入")
    if new:
        cur.executemany("""INSERT INTO video_study_session
                           (id,class_id,student_id,task_id,asset,revision,opened_at,last_at,position_ms,closed)
                           VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,1)""", new)
    cur.execute("""SELECT session_id,event_key,from_ms,to_ms,began,ended,speed FROM video_span
                   WHERE class_id=%s AND asset=%s AND revision=%s""", (cid, key, rev))
    existing = {(e["session_id"], e["event_key"]): (e["from_ms"], e["to_ms"], e["began"], e["ended"], e["speed"])
                for e in cur.fetchall()}
    missing = []
    for event in events:
        identity = event[4:6]
        if identity not in existing:
            missing.append(event)
        else:
            _check(existing[identity] == event[6:], "已有区间与附件不符，未覆盖")
    if missing:
        cur.executemany("""INSERT INTO video_span
                           (class_id,student_id,asset,revision,session_id,event_key,from_ms,to_ms,began,ended,speed)
                           VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)""", missing)
    cur.execute("SELECT student_id,submit_at FROM task_submission WHERE task_id=%s AND deleted=0", (task_id,))
    submitted = {r["student_id"]: r["submit_at"] for r in cur.fetchall()}
    _check(len(submitted) == cur.rowcount, "检测到重复的视频任务提交")
    for name, stamp in completed.items():
        if users[name] in submitted:
            _check(submitted[users[name]] == stamp, f"{name} 已有提交时间与附件不符")
            continue
        cur.execute("""INSERT INTO task_submission
                       (created_at,updated_at,deleted,status,student_id,submit_at,submit_text,task_id)
                       VALUES (%s,%s,0,'SUBMITTED',%s,%s,%s,%s)""",
                    (stamp, stamp, users[name], stamp, "全部关联视频均已达到 90% 覆盖要求", task_id))


def prepare(conn, api, materials):
    """Return the actual bindings. The caller must commit before querying analytics."""
    _check(not conn.get_autocommit(), "请使用独立的非自动提交连接")
    demo, groups, completed = _history(materials)
    with conn.cursor() as cur:
        section, users, chapter, nodes = _context(cur, demo)
        rid, asset = _resource(cur, api, materials / "循环边界与函数返回值.mp4", section, chapter, nodes)
        task_id = _task(cur, section, chapter, nodes, rid)
        _records(cur, section["id"], task_id, asset, users, groups, completed)
    return {"classId": section["id"], "resourceId": rid, "taskId": task_id,
            "asset": asset["key"], "revision": asset["revision"], "url": asset["url"],
            "sessions": len(groups), "spans": sum(map(len, groups.values())), "completed": len(completed)}
