"""Portable tests for the exact workflow files, without Dify, a key, or network access."""
import json
import unittest

import yaml
if __package__:
    from . import build
else:
    import build


def run(step, **args):
    scope = {}
    exec(compile(step["data"]["code"], step["data"]["title"], "exec"), scope)
    return scope["main"](**args)


def graph(scene):
    return build.build(scene)["workflow"]["graph"]


def steps(scene):
    return {int(n["id"][-2:]): n for n in graph(scene)["nodes"]}


class WorkflowTests(unittest.TestCase):
    def test_portable_apps(self):
        for scene in build.NAMES:
            with self.subTest(scene=scene):
                doc = build.build(scene)
                self.assertEqual(yaml.safe_load((build.OUT / (scene + ".yml")).read_text(encoding="utf-8")), doc)
                env, = doc["workflow"]["environment_variables"]
                self.assertEqual((env["name"], env["value"], env["value_type"]), ("GEMINI_API_KEY", "", "secret"))
                flow = doc["workflow"]["graph"]
                nodes = {n["id"]: n["data"] for n in flow["nodes"]}
                self.assertEqual(len(nodes), len(flow["nodes"]))
                self.assertEqual(len(nodes), len(flow["edges"]) + 1)
                start, = [k for k, v in nodes.items() if v["type"] == "start"]
                api, = [v for v in nodes.values() if v["type"] == "http-request"]
                self.assertEqual(api["url"], build.URL)
                self.assertEqual(api["params"], "")
                self.assertEqual(api["retry_config"]["max_retries"], 0)
                self.assertTrue(api["ssl_verify"])
                self.assertFalse(api["retry_config"]["retry_enabled"])
                self.assertEqual(api["authorization"]["config"]["api_key"], "{{#env.GEMINI_API_KEY#}}")
                visited = set()

                def walk(n, requested):
                    self.assertNotIn(n, visited)
                    visited.add(n)
                    node = nodes[n]
                    if node["type"] == "http-request":
                        requested += 1
                    edges = [e for e in flow["edges"] if e["source"] == n]
                    if node["type"] in ("end", "answer"):
                        self.assertFalse(edges)
                        self.assertEqual(requested, 0 if "不调用" in node["title"] else 1)
                    elif node["type"] == "if-else":
                        self.assertEqual({e["sourceHandle"] for e in edges}, {"true", "false"})
                    else:
                        self.assertEqual(len(edges), 1)
                    for e in edges:
                        self.assertEqual(e["data"]["targetType"], nodes[e["target"]]["type"])
                        walk(e["target"], requested)

                walk(start, 0)
                self.assertEqual(visited, set(nodes))

    def test_material_gate(self):
        for scene in build.NAMES.keys() - {"chat"}:
            flow = steps(scene)
            args = {"context": "{}"}
            if scene == "exam":
                args["context"] = '{"questions":[]}'
            if scene == "homework":
                args = run(flow[2], context='{"weights":{"R":30,"L":25,"K":30,"I":15},"totalScore":50,"submitText":[]}')
            self.assertEqual(run(flow[3], **args)["ready"], "no")
            self.assertTrue(json.loads(run(flow[5])["result"])["reviewFlags"])

    def test_http_payload(self):
        for scene in build.NAMES:
            arg = 'print("hello")\n\\n中文'
            text = json.dumps({"questions": [{"stem": arg}]}) if scene == "exam" else arg
            req = json.loads(run(steps(scene)[10], context=text)["request"])
            self.assertEqual(req["contents"][0]["parts"][0]["text"], text)
            self.assertEqual("responseJsonSchema" in req["generationConfig"], scene != "chat")
        for status, body in [(429, "{}"), (200, '{"candidates":[{"finishReason":"MAX_TOKENS"}]}')]:
            with self.assertRaises(ValueError):
                run(steps("homework")[12], status=status, body=body)

    def test_exam_prompt_retains_rules_and_drops_only_exact_duplicate(self):
        step = steps("exam")[10]
        schema = build.contract("exam")[3]
        for spec, duplicate in [(schema, True), ({"type": "string"}, False)]:
            suffix = "\n仅输出符合以下结构的 JSON " + json.dumps(spec)
            system = "教师要求" + suffix + "\n材料处理规则"
            payload = json.loads(run(step, context='{"questions":[{"points":[]}]}', system=system)["request"])
            text = payload["systemInstruction"]["parts"][0]["text"]
            self.assertIn("教师要求", text)
            self.assertTrue(text.endswith("\n材料处理规则"))
            self.assertEqual(suffix in text, not duplicate)
            self.assertEqual(payload["generationConfig"]["responseJsonSchema"], build.exam_wire_contract())
            self.assertEqual(payload["generationConfig"]["maxOutputTokens"], 1024)

    def test_exam_uses_json_body_instead_of_sse_attachment(self):
        # In Dify 1.15 Gemini SSE arrives as a .bin file, with an empty body.
        flow = steps("exam")
        api = flow[11]["data"]
        self.assertTrue(api["url"].endswith(":generateContent"))
        self.assertNotIn("event-stream", api["headers"])
        self.assertEqual(api["params"], "")
        with self.assertRaisesRegex(ValueError, "附件"):
            run(flow[12], status=200, body="")

    def test_exam_json_requires_complete_result(self):
        step = steps("exam")[12]
        parts = [{"text": "忽略", "thought": True}, {"text": '{"overallComment":"列表'},
                 {"text": '可变","questions":[{"questionId":3,"comment":"好","analysis":"正确"}],'
                          '"gradingPoints":[{"questionId":3,"name":"特征"}],"notes":[]}'}]
        def reply(reason, parts=parts):
            return json.dumps({"candidates": [{"content": {"parts": parts}, "finishReason": reason}]})
        body = reply("STOP")
        self.assertEqual(json.loads(run(step, body=body, status=200)["raw"])["overallComment"], "列表可变")
        for bad in [reply("MAX_TOKENS"), reply("SAFETY"), reply("STOP", parts[:2]), reply("STOP", []),
                    "data: {}", "[]", '{"error":{}}', '{"candidates":[]}']:
            with self.assertRaises(ValueError):
                run(step, status=200, body=bad)
        with self.assertRaises(ValueError):
            run(step, status=503, body=body)

    def test_exam_links_feedback_and_points_by_id(self):
        flow = steps("exam")
        questions = [{"questionId": n, "analysis": "分析", "comment": "评语"} for n in (11, 12)]
        points = [{"questionId": n, "name": "要点", "maxScore": 5, "score": 5,
                   "evidence": str(n), "reason": "正确", "issue": "无"} for n in (12, 11)]
        notes = [{"questionId": 12, "kind": "improvements", "text": "补充示例"}]
        def parse():
            answer = {"questions": questions, "gradingPoints": points, "notes": notes, "overallComment": "总评"}
            frame = {"candidates": [{"content": {"parts": [{"text": json.dumps(answer)}]}, "finishReason": "STOP"}]}
            return json.loads(run(flow[12], status=200, body=json.dumps(frame))["raw"])
        result = parse()["questions"]
        self.assertEqual([q["gradingPoints"][0]["evidence"] for q in result], ["11", "12"])
        self.assertEqual([q["improvements"] for q in result], [[], ["补充示例"]])
        for item, key, value in [(points[0], "questionId", 17), (questions[0], "questionId", 12),
                                  (notes[0], "kind", "gradingPoints"), (notes[0], "questionId", 0)]:
            old = item[key]
            item[key] = value
            with self.assertRaises(ValueError):
                parse()
            item[key] = old
        payload = json.loads(run(flow[10], context=json.dumps({"questions": questions}))["request"])
        self.assertEqual(payload["generationConfig"]["maxOutputTokens"], build.contract("exam")[2])

    def test_exam_rejects_unquoted_points(self):
        flow = steps("exam")
        q = {"questionId": 8, "stem": "列表可变吗？", "studentAnswer": "列表可变。", "maxScore": 5,
             "points": [{"name": "判断", "maxScore": 5}]}
        prepared = run(flow[3], context=json.dumps({"questions": [q]}))
        point = {"name": "判断", "score": 5, "maxScore": 5, "reason": "正确", "issue": "无", "evidence": "列表可变"}
        row = {"questionId": 8, "gradingPoints": [point], "comment": "正确", "analysis": "理解可变性",
               "missingPoints": [], "reviewFlags": [], "improvements": []}
        def checked():
            raw = json.dumps({"questions": [row], "overallComment": "正确"})
            return json.loads(run(flow[13], raw=raw, context=prepared["context"])["result"])
        self.assertEqual(checked()["questions"][0]["score"], 5)
        point["evidence"] = "不存在的引用"
        with self.assertRaises((ValueError, AssertionError)):
            checked()

    def test_feedback(self):
        flow = steps("homework")
        text = "使用列表推导式统计正数"
        args = run(flow[2], context=json.dumps({
            "totalScore": 50, "weights": {"R": 30, "L": 25, "K": 30, "I": 15},
            "submitText": [{"location": "Word 第1段", "text": text}], "knowledgePoints": [],
        }))
        ready = run(flow[3], **args)
        self.assertEqual(ready["ready"], "yes")
        result = {"dimensions": [
            {"dimensionCode": c, "score": score, "evidence": text, "reason": "目标清楚"}
            for c, score in zip("RLKI", [90, 80, 85, 70])],
            "knowledgePoints": [], "overallComment": "建议补充边界样例"}
        body = {"candidates": [{"finishReason": "STOP", "content": {"parts": [{"text": json.dumps(result)}]}}]}
        raw = run(flow[12], body=json.dumps(body), status=200)
        checked = run(flow[13], context=ready["context"], **raw)
        self.assertEqual(json.loads(run(flow[14], context=ready["context"], **checked)["result"])["suggestedScore"], 41.5)
        result["dimensions"][0]["evidence"] = "伪造引用"
        with self.assertRaises((AssertionError, ValueError)):
            run(flow[13], context=ready["context"], raw=json.dumps(result))


if __name__ == "__main__":
    unittest.main()
