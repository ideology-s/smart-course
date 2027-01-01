"""Prepare the pending PDF in the isolated demo, using the normal teacher/student APIs."""

import json
from pathlib import Path


TITLE = "Python 数据清洗实验报告"
FILENAME = "Python数据清洗实验报告.pdf"
TOPICS = ("缺失值识别", "缺失值处理", "重复值处理")
WEIGHTS = {"R": 30, "L": 25, "K": 30, "I": 15}


def _check(ok, message):
    if not ok:
        raise RuntimeError(f"实验报告：{message}")


def _identify(conn):
    with conn.cursor() as cur:
        cur.execute("SELECT DATABASE() AS db")
        _check(cur.fetchone()["db"] == "smart_course_expert_demo", "仅允许操作独立演示库")
        cur.execute("""
            SELECT t.id, c.id AS class_id, c.course_id, c.teacher_id
              FROM learning_task t
              JOIN teaching_class c ON c.id=t.class_id AND c.deleted=0
              JOIN course k ON k.id=c.course_id AND k.deleted=0
              JOIN `user` u ON u.id=c.teacher_id AND u.deleted=0
             WHERE t.deleted=0 AND t.creator_id=c.teacher_id AND u.username='demoTeacher'
               AND k.course_name='Python编程与数据分析基础'
               AND c.class_name='Python 数据分析 · 演示 01 班'
               AND t.task_title=%s AND t.task_type='HOMEWORK' AND t.total_score=50
        """, (TITLE,))
        tasks = cur.fetchall()
        _check(len(tasks) == 1, "请核对课程、班级和唯一的 50 分种子任务")
        task = tasks[0]
        cur.execute("""
            SELECT u.username,u.id FROM class_student s JOIN `user` u ON u.id=s.student_id
             WHERE s.class_id=%s AND s.status='ACTIVE' AND s.deleted=0
               AND u.deleted=0 AND u.user_type='STUDENT'
        """, (task["class_id"],))
        rows = cur.fetchall()
        ids = {r["username"]: r["id"] for r in rows}
        _check(len(rows) == 30 and set(ids) == {f"demo{i:02}" for i in range(1, 31)},
               "班级成员与 30 名演示学生不符")
        cur.execute("""
            SELECT id,node_name FROM knowledge_node
             WHERE formal_course_id=%s AND deleted=0 AND status='CONFIRMED'
               AND node_name IN (%s,%s,%s)
        """, (task["course_id"], *TOPICS))
        rows = cur.fetchall()
        topics = {row["node_name"]: row["id"] for row in rows}
        _check(len(rows) == len(topics) == len(TOPICS), "知识点缺失或重名")
        return task, ids["demo19"], [topics[name] for name in TOPICS]


def prepare(conn, api, materials, *, read_only=False):
    """Return a non-sensitive readiness summary. Never reset a submitted or graded report."""
    seed, sid, nodes = _identify(conn)
    tid = seed["id"]
    for client, name, uid in ((api, "demoTeacher", seed["teacher_id"]), (api.student, "demo19", sid)):
        user = client("GET", "/api/auth/me")
        _check((user["username"], user["id"]) == (name, uid), "接口账号与演示库不一致")

    path = f"/api/tasks/{tid}"
    grading = f"/api/grading/tasks/{tid}"
    task = api("GET", path)
    _check(task["classId"] == seed["class_id"] and task["creatorId"] == seed["teacher_id"]
           and task["taskTitle"] == TITLE and task["taskType"] == "HOMEWORK"
           and task["totalScore"] == 50 and task["status"] == "PUBLISHED",
           "接口返回的任务不符，或任务已结束、已发布成绩，保留原状")
    _check(all(s in task["description"] for s in ("Python", "订单", "清洗", "前后")), "任务要求已变化")
    submissions = path + "/submissions"
    rows = api("GET", submissions)
    rubric = api("GET", grading + "/rubric")
    # An empty rubric topic list inherits the task's knowledge nodes in GradingDesk.
    _check(rubric["enabled"] and rubric["weights"] == WEIGHTS
           and (not rubric.get("knowledgeNodeIds") or rubric["knowledgeNodeIds"] == nodes),
           "评分标准已被修改，请核对智能批改开关、权重和知识点")
    if not rows:
        _check(not read_only, "未发现待批改的报告，只有 setup 可以导入")
        pdf = materials / FILENAME
        if not pdf.is_file():
            pdf = Path(__file__).resolve().parents[2] / "docs" / "TASK-07" / "samples" / FILENAME
        _check(pdf.is_file() and pdf.read_bytes().startswith(b"%PDF-"), "找不到演示 PDF")
        if json.loads(task.get("knowledgeNodeIdsJson") or "[]") != nodes:
            task = api("PUT", path, json={"knowledgeNodeIds": nodes})
        _check(json.loads(task["knowledgeNodeIdsJson"]) == nodes, "任务知识点更新失败")
        with pdf.open("rb") as stream:
            upload = api.student("POST", "/api/files/upload", files={"file": (FILENAME, stream, "application/pdf")})
        _check(upload["fileSize"] == pdf.stat().st_size and upload["fileUrl"].startswith(f"/uploads/users/{sid}/"),
               "文件上传不完整或归属异常")
        _check(not api("GET", submissions), "已有提交，停止写入")
        api.student("POST", submissions, json={"studentId": sid, "submitFileName": FILENAME,
                                              "submitFileUrl": upload["fileUrl"]})
        rows = api("GET", submissions)

    _check(json.loads(task["knowledgeNodeIdsJson"]) == nodes, "已有提交的任务知识点不符，保留原状")
    _check(len(rows) == 1 and rows[0]["studentId"] == sid, "提交记录不符，保留原状")
    sub = rows[0]
    _check(sub["status"] == "SUBMITTED" and sub.get("submitFileName") == FILENAME
           and not sub.get("submitText") and sub.get("score") is None and not sub.get("teacherComment"),
           "报告不是待批改 PDF，保留原状")
    desk = api("GET", f"{grading}/items/{sub['id']}")
    _check(desk["state"] == "PENDING" and not any(desk.get(k) for k in
           ("suggestion", "history", "rounds", "draft", "confirmed")), "已有批改记录，保留原状")
    pages = [b for b in desk["blocks"] if b["location"].startswith("PDF 第 ") and b["text"].strip()]
    text = "".join(b["text"] for b in pages)
    _check(len(pages) == 2 and not desk.get("warning") and all(term in text for term in ("清洗", "116", "115")),
           "批改页未能完整读取报告，请核对 PDF 和附件目录")
    preview, = api("GET", "/api/teacher/grades/publication", params={"taskIds": tid})
    _check(not preview["published"] and preview["expected"] == 30 and preview["pending"] == 1
           and preview["missing"] == 29, "发布预览与 1 份待批改、29 人未提交不符")
    return {"taskId": tid, "submissionId": sub["id"], "studentId": sid, "state": desk["state"],
            "pdfPages": len(pages), "pdfChars": len(text), "knowledgeNodeIds": nodes,
            "weights": rubric["weights"], "deadlineAt": task["deadlineAt"],
            "missing": preview["missing"], "published": preview["published"], "problems": preview["problems"]}
