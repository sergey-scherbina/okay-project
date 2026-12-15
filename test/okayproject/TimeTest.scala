package okayproject

class TimeTest extends munit.FunSuite:
  test("epoch zero") {
    assertEquals(Time.isoFromEpochSeconds(0L), "1970-01-01T00:00:00Z")
  }

  test("a leap day") {
    assertEquals(Time.isoFromEpochSeconds(951782400L), "2000-02-29T00:00:00Z")
  }

  test("a modern instant") {
    assertEquals(Time.isoFromEpochSeconds(1704067200L), "2024-01-01T00:00:00Z")
  }

  test("time of day") {
    assertEquals(Time.isoFromEpochSeconds(3661L), "1970-01-01T01:01:01Z")
  }
