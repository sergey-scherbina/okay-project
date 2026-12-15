package okayproject

class ClaimStateTest extends munit.FunSuite:
  private def ev(seq: Long, ts: String, tpe: String, data: J): Event =
    Event(seq, ts, "test", tpe, data, "")

  private val t0 = "2026-01-01T00:00:00Z"
  private val base = Vector(
    ev(0, t0, "project.init", J.obj("name" -> J.str("demo"))),
    ev(1, t0, "task.open", J.obj("task" -> J.str("t"), "title" -> J.str("T")))
  )

  private def claim(seq: Long, ts: String, agent: String, force: Boolean = false): Event =
    ev(seq, ts, "task.claim", J.obj("task" -> J.str("t"), "agent" -> J.str(agent), "force" -> J.bool(force)))

  private def fold(events: Event*) = Fold.fold(base ++ events)

  test("iso timestamps parse back to epoch seconds") {
    assertEquals(Time.epochFromIso("1970-01-01T00:00:00Z"), Some(0L))
    val now = 1797000000L
    assertEquals(Time.epochFromIso(Time.isoFromEpochSeconds(now)), Some(now))
    assertEquals(Time.epochFromIso("2024-02-29T12:00:00Z").map(Time.isoFromEpochSeconds), Some("2024-02-29T12:00:00Z"))
    assertEquals(Time.epochFromIso("nonsense"), None)
  }

  test("a claim records agent and heartbeat") {
    val st = fold(claim(2, t0, "a")).toOption.get
    val c = st.tasks("t").claim.get
    assertEquals((c.agent, c.since, c.heartbeat), ("a", t0, t0))
  }

  test("a live claim by another agent is refused") {
    assert(fold(claim(2, t0, "a"), claim(3, "2026-01-01T00:30:00Z", "b")).isLeft)
  }

  test("a stale claim may be taken over, a live one only with force") {
    assert(fold(claim(2, t0, "a"), claim(3, "2026-01-01T00:46:00Z", "b")).isRight)
    assert(fold(claim(2, t0, "a"), claim(3, "2026-01-01T00:10:00Z", "b", force = true)).isRight)
  }

  test("heartbeat keeps the claim alive and records progress") {
    val hb = ev(3, "2026-01-01T00:40:00Z", "task.heartbeat",
      J.obj("task" -> J.str("t"), "agent" -> J.str("a"), "progress" -> J.str("half")))
    val st = fold(claim(2, t0, "a"), hb).toOption.get
    assertEquals(st.tasks("t").claim.get.progress, Some("half"))
    assert(fold(claim(2, t0, "a"), hb, claim(4, "2026-01-01T01:00:00Z", "b")).isLeft)
  }

  test("heartbeat from another agent is refused") {
    val hb = ev(3, t0, "task.heartbeat", J.obj("task" -> J.str("t"), "agent" -> J.str("b")))
    assert(fold(claim(2, t0, "a"), hb).isLeft)
  }

  test("release and close clear the claim") {
    val release = ev(3, t0, "task.release", J.obj("task" -> J.str("t")))
    assertEquals(fold(claim(2, t0, "a"), release).toOption.get.tasks("t").claim, None)
    val close = ev(3, t0, "task.close", J.obj("task" -> J.str("t")))
    assertEquals(fold(claim(2, t0, "a"), close).toOption.get.tasks("t").claim, None)
    assert(fold(release.copy(seq = 2)).isLeft)
  }

  test("a closed task cannot be claimed") {
    assert(fold(ev(2, t0, "task.close", J.obj("task" -> J.str("t"))), claim(3, t0, "a")).isLeft)
  }

  test("state patches merge as RFC 7396") {
    val p1 = ev(2, t0, "state.patch", J.obj("patch" -> J.obj("a" -> J.num(1), "o" -> J.obj("x" -> J.num(1), "y" -> J.num(2)))))
    val p2 = ev(3, t0, "state.patch", J.obj("patch" -> J.obj("a" -> J.Null, "o" -> J.obj("y" -> J.num(3)), "b" -> J.arr(J.num(1)))))
    val st = fold(p1, p2).toOption.get
    assertEquals(J.render(st.facts), """{"o":{"x":1,"y":3},"b":[1]}""")
    val reset = ev(4, t0, "state.reset", J.obj())
    assertEquals(J.render(fold(p1, p2, reset).toOption.get.facts), "{}")
  }

  test("a non-object patch is refused") {
    assert(fold(ev(2, t0, "state.patch", J.obj("patch" -> J.arr()))).isLeft)
  }

  test("claims and facts survive the snapshot codec") {
    val p1 = ev(3, t0, "state.patch", J.obj("patch" -> J.obj("k" -> J.str("v"))))
    val st = fold(claim(2, t0, "a"), p1).toOption.get
    assertEquals(Codec.stateFromCacheJson(Codec.stateToCacheJson(st)), Right(st))
  }
