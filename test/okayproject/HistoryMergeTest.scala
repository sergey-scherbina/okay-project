package okayproject

class HistoryMergeTest extends munit.FunSuite:
  private def ev(seq: Long, ts: String, tpe: String, data: J): Event =
    Event(seq, ts, "test", tpe, data, "")

  private val init =
    ev(0, "2026-01-01T00:00:00Z", "project.init", J.obj("name" -> J.str("demo")))
  private val repo =
    ev(1, "2026-01-01T00:00:01Z", "repo.add", J.obj("repo" -> J.str("api"), "path" -> J.str("api")))
  private val base = Vector(init, repo)

  private def task(seq: Long, ts: String, id: String, title: String): Event =
    ev(seq, ts, "task.open", J.obj("task" -> J.str(id), "title" -> J.str(title)))

  private def note(seq: Long, ts: String, id: String, text: String): Event =
    ev(seq, ts, "note.add", J.obj("note" -> J.str(id), "text" -> J.str(text)))

  test("merges a forked history and orders the tails by time") {
    val local = base :+ task(2, "2026-01-01T00:00:05Z", "t1", "Later")
    val remote = base :+ note(2, "2026-01-01T00:00:03Z", "n1", "Earlier")
    val (events, report) = Journal.mergeEvents(local, remote).toOption.get
    assertEquals(report.origin, 2)
    assertEquals(report.localTail, 1)
    assertEquals(report.remoteTail, 1)
    assertEquals(events.map(_.tpe), Vector("project.init", "repo.add", "note.add", "task.open"))
  }

  test("the result does not depend on which side is local") {
    val a = base :+ task(2, "2026-01-01T00:00:05Z", "t1", "Later")
    val b = base :+ note(2, "2026-01-01T00:00:03Z", "n1", "Earlier")
    val ab = Journal.mergeEvents(a, b).toOption.get._1.map(_.identity)
    val ba = Journal.mergeEvents(b, a).toOption.get._1.map(_.identity)
    assertEquals(ab, ba)
  }

  test("merging a history with itself changes nothing") {
    val (events, report) = Journal.mergeEvents(base, base).toOption.get
    assertEquals(events.length, 2)
    assertEquals(report.localTail, 0)
    assertEquals(report.remoteTail, 0)
    assertEquals(report.order, "none")
  }

  test("unrelated histories are refused") {
    val other =
      Vector(ev(0, "2026-01-01T00:00:00Z", "project.init", J.obj("name" -> J.str("other"))))
    assert(Journal.mergeEvents(base, other).isLeft)
  }

  test("a conflict is reported, not silently dropped") {
    val local = base :+ task(2, "2026-01-01T00:00:05Z", "t1", "A")
    val remote = base :+ task(2, "2026-01-01T00:00:06Z", "t1", "B")
    val result = Journal.mergeEvents(local, remote)
    assert(result.isLeft)
    assert(result.left.toOption.get.contains("invalid"))
  }

  test("identical events are deduplicated") {
    val shared = note(3, "2026-01-01T00:00:30Z", "n1", "Shared")
    val local = base ++ Vector(note(2, "2026-01-01T00:00:10Z", "n2", "A"), shared)
    val remote = base ++ Vector(shared, note(2, "2026-01-01T00:00:20Z", "n3", "B"))
    val (events, report) = Journal.mergeEvents(local, remote).toOption.get
    assertEquals(report.duplicates, 1)
    assertEquals(events.map(_.identity).distinct.length, events.length)
    assertEquals(events.map(_.tpe).count(_ == "note.add"), 3)
  }
