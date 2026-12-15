package okayproject

/** Line diff used to inspect the versions kept in the history. */
object Diff:
  final case class Line(kind: Char, text: String)

  def lines(a: String, b: String): Vector[Line] =
    lineDiff(a.split("\n", -1).toVector, b.split("\n", -1).toVector)

  /** (added, removed) line counts. */
  def stats(a: String, b: String): (Int, Int) =
    val diff = lines(a, b)
    (diff.count(_.kind == '+'), diff.count(_.kind == '-'))

  def unified(a: String, b: String, fromLabel: String, toLabel: String, context: Int = 3): String =
    val diff = lines(a, b)
    val changed = diff.indices.filter(i => diff(i).kind != ' ')
    if changed.isEmpty then ""
    else
      val ranges = Vector.newBuilder[(Int, Int)]
      var start = Math.max(0, changed.head - context)
      var end = Math.min(diff.length, changed.head + context + 1)
      changed.tail.foreach { index =>
        if index - context <= end then end = Math.min(diff.length, index + context + 1)
        else
          ranges += (start -> end)
          start = Math.max(0, index - context)
          end = Math.min(diff.length, index + context + 1)
      }
      ranges += (start -> end)

      val sb = new StringBuilder
      sb.append(s"--- $fromLabel\n")
      sb.append(s"+++ $toLabel\n")
      ranges.result().foreach { case (from, to) =>
        val before = diff.take(from)
        val oldStart = before.count(_.kind != '+') + 1
        val newStart = before.count(_.kind != '-') + 1
        val slice = diff.slice(from, to)
        val oldCount = slice.count(_.kind != '+')
        val newCount = slice.count(_.kind != '-')
        sb.append(s"@@ -$oldStart,$oldCount +$newStart,$newCount @@\n")
        slice.foreach { line =>
          sb.append(line.kind)
          sb.append(line.text)
          sb.append('\n')
        }
      }
      sb.toString

  private def lineDiff(a: Vector[String], b: Vector[String]): Vector[Line] =
    val n = a.length
    val m = b.length
    // dp(i)(j) = length of the longest common subsequence of a(i..) and b(j..)
    val dp = Array.ofDim[Int](n + 1, m + 1)
    var i = n - 1
    while i >= 0 do
      var j = m - 1
      while j >= 0 do
        dp(i)(j) =
          if a(i) == b(j) then dp(i + 1)(j + 1) + 1
          else Math.max(dp(i + 1)(j), dp(i)(j + 1))
        j -= 1
      i -= 1

    val out = Vector.newBuilder[Line]
    var x = 0
    var y = 0
    while x < n && y < m do
      if a(x) == b(y) then
        out += Line(' ', a(x))
        x += 1
        y += 1
      else if dp(x + 1)(y) >= dp(x)(y + 1) then
        out += Line('-', a(x))
        x += 1
      else
        out += Line('+', b(y))
        y += 1
    while x < n do
      out += Line('-', a(x))
      x += 1
    while y < m do
      out += Line('+', b(y))
      y += 1
    out.result()
