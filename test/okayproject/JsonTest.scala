package okayproject

class JsonTest extends munit.FunSuite:
  test("parse and render round trip through the AST") {
    val input = """{"a":[1,2.5,-3e10,true,null,"x\n\"y\""],"b":{"c":"d"}}"""
    val parsed = J.parse(input)
    assert(parsed.isRight, parsed.toString)
    val once = J.render(parsed.toOption.get)
    assertEquals(J.parse(once), parsed)
  }

  test("numbers keep their raw literal") {
    assertEquals(J.render(J.Num("1.50")), "1.50")
    assertEquals(J.render(J.Num("-3e10")), "-3e10")
  }

  test("strings are escaped on the way out") {
    assertEquals(J.render(J.str("a\nb\tc\"d\\e")), "\"a\\nb\\tc\\\"d\\\\e\"")
  }

  test("unicode escapes are decoded") {
    assertEquals(J.parse("\"\\u0416\""), Right(J.Str("Ж")))
  }

  test("field access ignores order and duplicates resolve to the last") {
    val j = J.parse("""{"a":1,"b":2,"a":3}""").toOption.get
    assertEquals(j.longField("a"), Some(3L))
    assertEquals(j.strField("missing"), None)
  }

  test("invalid json is rejected") {
    assert(J.parse("{").isLeft)
    assert(J.parse("""{"a":}""").isLeft)
    assert(J.parse("[1,2").isLeft)
    assert(J.parse("nope").isLeft)
  }
