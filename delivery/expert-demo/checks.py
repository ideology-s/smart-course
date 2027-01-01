"""Read-only rehearsal checks against the imported files, demo DB and teacher API."""
from collections import Counter, defaultdict
import json
import re

import runtime
import video


def _require(condition, message):
    if not condition:
        raise ValueError(message)


def _playback(cur, api, cid, users, groups, completed, exam):
    page = api("GET", "/api/video-study", params={"classId": cid})
    _require(page["className"] == video.CLASS and page["people"] == len(users), "视频教学班不符")
    item, = [v for v in page["videos"] if v["asset"]["title"] == video.TITLE]
    asset = item["asset"]
    task, = [t for t in asset["tasks"] if t["title"] == video.TASK and t["monitored"]]
    _require(task["threshold"] == 90 and asset["duration"] == 240 and
             {(m["name"], m["start"], m["end"]) for m in asset["markers"]} >=
             {("range函数", 0, 120), ("返回值", 120, 240)}, "视频时长、达标条件或知识点标记不符")

    # Compare whole sessions, including duplicate spans, irrespective of local IDs.
    cur.execute("""SELECT s.id,s.student_id,s.opened_at,s.last_at,s.position_ms,
                          v.from_ms,v.to_ms,v.began,v.ended,v.speed
                   FROM video_study_session s LEFT JOIN video_span v
                     ON v.session_id=s.id AND v.student_id=s.student_id AND v.class_id=s.class_id
                    AND v.asset=s.asset AND v.revision=s.revision
                   WHERE s.class_id=%s AND s.task_id=%s AND s.asset=%s AND s.revision=%s""",
                (cid, task["id"], asset["key"], asset["revision"]))
    imported = defaultdict(list)
    session_attrs = {}
    for row in cur.fetchall():
        session_attrs[row["id"]] = (row["student_id"], row["opened_at"], row["last_at"], row["position_ms"])
        imported[row["id"]].append(tuple(row[k] for k in ("from_ms", "to_ms", "began", "ended", "speed")))
    reference = Counter()
    for (name, _), parts in groups.items():
        last = max(parts, key=lambda p: p[3])
        reference[(users[name], min(p[2] for p in parts), last[3], last[1]), tuple(sorted(parts))] += 1
    actual = Counter((session_attrs[k], tuple(sorted(parts))) for k, parts in imported.items())
    _require(actual == reference, "会话、播放位置或观看区间与附件不符")
    cur.execute("""SELECT student_id,submit_at,status FROM task_submission
                   WHERE task_id=%s AND deleted=0""", (task["id"],))
    submissions = cur.fetchall()
    _require(len(submissions) == len(completed) and
             {(r["student_id"], r["submit_at"], r["status"]) for r in submissions} ==
             {(users[name], when, "SUBMITTED") for name, when in completed.items()}, "视频提交时间与附件不符")
    stats = item["stats"]
    _require((stats["completed"], stats["learning"], stats["untouched"]) ==
             (len(completed), len({n for n, _ in groups}) - len(completed), len(users) - len({n for n, _ in groups})),
             "视频学习状态人数不符")
    detail = api("GET", "/api/video-study/detail", params={"classId": cid, "asset": asset["key"], "step": 10})
    segment = detail["timeline"][9]
    _require((segment["start"], segment["end"]) == (90, 100), "视频第十格时间不符")
    relation = api("GET", "/api/video-study/analysis", params={"classId": cid, "examId": exam, "metric": "coverage"})
    _require(relation["exam"] == video.EXAMS[1] and len(relation["points"]) == 29
             and relation["stats"]["pearson"] is not None, "综合测验关联分析数据不全")
    return {
        "taskId": task["id"], "asset": asset["key"], "sessions": len(imported),
        "spans": sum(map(len, imported.values())), "submissions": len(submissions),
        **{key: stats[key] for key in ("expected", "completed", "learning", "untouched", "completion", "average")},
        "segment10": {key: segment[key] for key in ("start", "end", "viewers", "reviewers", "repeated")},
        "examId": exam, "samples": len(relation["points"]), "pearson": round(relation["stats"]["pearson"], 4),
    }


def _opening(cur, api, cid, exam, users):
    scope = {"classId": cid, "taskId": exam}
    cur.execute("""SELECT student_id,score,outcome FROM grade_item
                   WHERE class_id=%s AND task_id=%s AND published_at IS NOT NULL""", (cid, exam))
    grades = cur.fetchall()
    counts = Counter(r["outcome"] for r in grades)
    matched = sorted(name for name, uid in users.items()
                     if any(r["student_id"] == uid and r["score"] == 86 for r in grades))
    _require(counts == {"SCORED": 29, "ABSENT": 1} and matched == ["demo15", "demo19"], "开场测验成绩不符")
    dashboard = api("GET", "/api/mastery", params=scope)
    nodes = {n["name"]: n for n in dashboard["nodes"]}
    loop, function = nodes["for循环"], nodes["函数定义与调用"]
    matrix = api("GET", "/api/mastery/heatmap", params={**scope, "keyword": "学生1", "pageSize": 30})
    rows = {r["student"]["id"]: r["cells"] for r in matrix["rows"]}
    heat = {name: [rows[users[name]][str(n["id"])]["mastery"] for n in (loop, function)] for name in matched}
    _require(heat == {"demo15": [100, 65], "demo19": [75, 90]}, "热力图两人知识点得分率不符")

    cur.execute("SELECT snapshot_json FROM exam_publication WHERE task_id=%s AND class_id=%s", (exam, cid))
    snapshot = json.loads(cur.fetchone()["snapshot_json"])
    third, = [q for q in snapshot["questions"] if q["sortOrder"] == 3]
    answers = api("GET", f"/api/mastery/nodes/{loop['id']}", params={**scope, "studentId": users["demo19"]})
    evidence, = [a for a in answers["answers"] if a["questionId"] == third["id"]]
    expected = json.loads(third["answerJson"])
    _require("range(2, 8, 2)" in third["stem"] and third["stem"] == evidence["stem"]
             and evidence["answer"] == "对" and expected == "错" and evidence["score"] == 0,
             "19号第3题作答或发布快照不符")
    return {"taskId": exam, "outcomes": dict(counts), "score86": matched, "loopAverage": loop["stats"]["average"],
            "loopAndFunction": heat, "question3": {"id": third["id"], "answer": evidence["answer"],
            "reference": expected, "score": evidence["score"], "full": evidence["full"]}}


def _bank(api, cid):
    weak = api("GET", "/api/papers/ai-weaknesses", params={"classId": cid})
    _require(weak["className"] == video.CLASS and weak["weakPoints"], "演示班无薄弱点可展示")
    pool = api("GET", "/api/questions", params={"pageSize": 300, "questionType": "SINGLE"})
    _require(pool["total"] == len(pool["records"]), "单选题超出单页检查范围")
    stock = Counter()
    for row in pool["records"]:
        if row["status"] != "PUBLISHED" or not row["validKnowledgeNodeIds"] or not row["stem"].strip():
            continue
        choices = json.loads(row["optionsJson"] or "[]")
        answer = json.loads(row["answerJson"] or "null")
        if not isinstance(choices, list) or not 2 <= len(choices) <= 6 or not all(isinstance(x, str) for x in choices):
            continue
        labels = "ABCDEF"[:len(choices)]
        texts = {re.sub(rf"^{k}[.．、]\s*", "", x.strip()).strip() for k, x in zip(labels, choices)}
        if len(texts) == len(choices) and "" not in texts and answer in list(labels) and 0 < row["score"] <= 9999.99:
            stock[row["difficulty"]] += 1
    demand = {"EASY": 2, "MEDIUM": 2, "HARD": 1}
    _require(all(stock[k] >= n for k, n in demand.items()), "单选题库存不足")
    return {"assessed": weak["assessedCount"], "weakCount": len(weak["weakPoints"]),
            "weakPoints": [{k: p[k] for k in ("name", "average", "weakCount", "valid")} for p in weak["weakPoints"]],
            "singles": dict(stock), "required": demand}


def verify(conn, api):
    """Use only SELECT and teacher GET operations. Never generate or publish."""
    demo, groups, completed = video._history(runtime.FILES)
    with conn.cursor() as cur:
        section, users, _, _ = video._context(cur, demo)
        cid = section["id"]
        cur.execute("""SELECT task_title,id FROM learning_task WHERE class_id=%s AND deleted=0
                       AND task_type='EXAM' AND task_title IN (%s,%s)""", (cid, *video.EXAMS))
        tasks = {r["task_title"]: r["id"] for r in cur.fetchall()}
        _require(len(tasks) == cur.rowcount == 2, "两次演示测验不存在或标题重复")
        return {
            "opening": _opening(cur, api, cid, tasks[video.EXAMS[0]], users),
            "paper": _bank(api, cid),
            "video": _playback(cur, api, cid, users, groups, completed, tasks[video.EXAMS[1]]),
        }
