package okayproject

/** Minimal JSON AST, parser and printer.
  *
  * Numbers keep their raw literal, so a value parsed from the journal renders
  * back byte for byte. That matters for the journal's hash chain.
  */
sealed trait J

object J:
  case object Null extends J
  final case class Bool(value: Boolean) extends J
  final case class Num(raw: String) extends J
  final case class Str(value: String) extends J
  final case class Arr(items: Vector[J]) extends J
  final case class Obj(fields: Vector[(String, J)]) extends J

  def obj(fields: (String, J)*): J = Obj(fields.toVector)
  def arr(items: J*): J = Arr(items.toVector)
  def str(value: String): J = Str(value)
  def num(value: Long): J = Num(value.toString)
  def bool(value: Boolean): J = Bool(value)

  extension (j: J)
    def field(key: String): Option[J] = j match
      case Obj(fields) => fields.reverseIterator.collectFirst { case (k, v) if k == key => v }
      case _           => None

    def strField(key: String): Option[String] =
      j.field(key).collect { case Str(s) => s }

    def longField(key: String): Option[Long] =
      j.field(key).collect { case Num(raw) => raw }.flatMap(_.toLongOption)

    def boolField(key: String): Option[Boolean] =
      j.field(key).collect { case Bool(b) => b }

    def arrField(key: String): Option[Vector[J]] =
      j.field(key).collect { case Arr(items) => items }

  /** RFC 7396 JSON Merge Patch. An existing key keeps its position. */
  def mergePatch(target: J, patch: J): J = patch match
    case Obj(patchFields) =>
      val base = target match
        case Obj(fields) => fields
        case _           => Vector.empty
      Obj(patchFields.foldLeft(base) { case (acc, (key, value)) =>
        val current = acc.reverseIterator.collectFirst { case (k, v) if k == key => v }
        (value, current) match
          case (Null, _)     => acc.filterNot(_._1 == key)
          case (_, None)     => acc :+ (key -> mergePatch(Null, value))
          case (_, Some(old)) =>
            val merged = mergePatch(old, value)
            acc.map { case (k, v) => if k == key then (k, merged) else (k, v) }
      })
    case other => other

  def render(j: J): String =
    val sb = new StringBuilder
    write(j, sb)
    sb.toString

  def renderPretty(j: J, indent: Int = 2): String =
    val sb = new StringBuilder
    writePretty(j, sb, 0, indent)
    sb.toString

  private def writePretty(j: J, sb: StringBuilder, level: Int, indent: Int): Unit =
    def newline(at: Int): Unit =
      sb.append('\n')
      var i = 0
      while i < at * indent do
        sb.append(' ')
        i += 1
    j match
      case Obj(fields) if fields.nonEmpty =>
        sb.append('{')
        fields.zipWithIndex.foreach { case ((key, value), index) =>
          if index > 0 then sb.append(',')
          newline(level + 1)
          writeString(key, sb)
          sb.append(": ")
          writePretty(value, sb, level + 1, indent)
        }
        newline(level)
        sb.append('}')
      case Arr(items) if items.nonEmpty =>
        sb.append('[')
        items.zipWithIndex.foreach { case (item, index) =>
          if index > 0 then sb.append(',')
          newline(level + 1)
          writePretty(item, sb, level + 1, indent)
        }
        newline(level)
        sb.append(']')
      case other => write(other, sb)

  private def write(j: J, sb: StringBuilder): Unit = j match
    case Null     => sb.append("null")
    case Bool(b)  => sb.append(if b then "true" else "false")
    case Num(raw) => sb.append(raw)
    case Str(s)   => writeString(s, sb)
    case Arr(items) =>
      sb.append('[')
      var first = true
      items.foreach { item =>
        if !first then sb.append(',')
        first = false
        write(item, sb)
      }
      sb.append(']')
    case Obj(fields) =>
      sb.append('{')
      var first = true
      fields.foreach { case (key, value) =>
        if !first then sb.append(',')
        first = false
        writeString(key, sb)
        sb.append(':')
        write(value, sb)
      }
      sb.append('}')

  private def writeString(s: String, sb: StringBuilder): Unit =
    sb.append('"')
    var i = 0
    while i < s.length do
      val c = s.charAt(i)
      c match
        case '"'  => sb.append("\\\"")
        case '\\' => sb.append("\\\\")
        case '\b' => sb.append("\\b")
        case '\f' => sb.append("\\f")
        case '\n' => sb.append("\\n")
        case '\r' => sb.append("\\r")
        case '\t' => sb.append("\\t")
        case _ if c < ' ' =>
          sb.append("\\u")
          val hex = Integer.toHexString(c.toInt)
          var pad = hex.length
          while pad < 4 do
            sb.append('0')
            pad += 1
          sb.append(hex)
        case _ => sb.append(c)
      i += 1
    sb.append('"')

  def parse(input: String): Either[String, J] =
    val parser = new Parser(input)
    try
      val value = parser.value()
      parser.skipWs()
      if !parser.atEnd then Left(s"unexpected trailing input at ${parser.pos}")
      else Right(value)
    catch
      case e: JsonError => Left(e.getMessage)

  private final class JsonError(message: String) extends Exception(message)

  private final class Parser(input: String):
    var pos = 0

    def atEnd: Boolean = pos >= input.length
    def peek: Char = input.charAt(pos)

    def fail(message: String): Nothing = throw new JsonError(s"$message at $pos")

    def skipWs(): Unit =
      while !atEnd && (peek == ' ' || peek == '\n' || peek == '\r' || peek == '\t') do pos += 1

    def value(): J =
      skipWs()
      if atEnd then fail("unexpected end of input")
      peek match
        case '{' => objectValue()
        case '[' => arrayValue()
        case '"' => Str(stringValue())
        case 't' => literal("true", Bool(true))
        case 'f' => literal("false", Bool(false))
        case 'n' => literal("null", Null)
        case c if c == '-' || (c >= '0' && c <= '9') => numberValue()
        case c => fail(s"unexpected character '$c'")

    private def objectValue(): J =
      pos += 1
      val fields = Vector.newBuilder[(String, J)]
      skipWs()
      if !atEnd && peek == '}' then
        pos += 1
        return Obj(fields.result())
      var done = false
      while !done do
        skipWs()
        if atEnd || peek != '"' then fail("expected string key")
        val key = stringValue()
        skipWs()
        if atEnd || peek != ':' then fail("expected ':'")
        pos += 1
        val value = this.value()
        fields += (key -> value)
        skipWs()
        if atEnd then fail("unterminated object")
        peek match
          case ',' => pos += 1
          case '}' =>
            pos += 1
            done = true
          case c => fail(s"expected ',' or '}', got '$c'")
      Obj(fields.result())

    private def arrayValue(): J =
      pos += 1
      val items = Vector.newBuilder[J]
      skipWs()
      if !atEnd && peek == ']' then
        pos += 1
        return Arr(items.result())
      var done = false
      while !done do
        items += value()
        skipWs()
        if atEnd then fail("unterminated array")
        peek match
          case ',' => pos += 1
          case ']' =>
            pos += 1
            done = true
          case c => fail(s"expected ',' or ']', got '$c'")
      Arr(items.result())

    private def stringValue(): String =
      pos += 1
      val sb = new StringBuilder
      var done = false
      while !done do
        if atEnd then fail("unterminated string")
        val c = input.charAt(pos)
        pos += 1
        c match
          case '"' => done = true
          case '\\' =>
            if atEnd then fail("unterminated escape")
            val e = input.charAt(pos)
            pos += 1
            e match
              case '"'  => sb.append('"')
              case '\\' => sb.append('\\')
              case '/'  => sb.append('/')
              case 'b'  => sb.append('\b')
              case 'f'  => sb.append('\f')
              case 'n'  => sb.append('\n')
              case 'r'  => sb.append('\r')
              case 't'  => sb.append('\t')
              case 'u' =>
                if pos + 4 > input.length then fail("bad unicode escape")
                val hex = input.substring(pos, pos + 4)
                pos += 4
                val code =
                  try Integer.parseInt(hex, 16)
                  catch case _: NumberFormatException => fail("bad unicode escape")
                sb.append(code.toChar)
              case other => fail(s"bad escape '\\$other'")
          case other => sb.append(other)
      sb.toString

    private def numberValue(): J =
      val start = pos
      if !atEnd && peek == '-' then pos += 1
      while !atEnd && peek >= '0' && peek <= '9' do pos += 1
      if !atEnd && peek == '.' then
        pos += 1
        while !atEnd && peek >= '0' && peek <= '9' do pos += 1
      if !atEnd && (peek == 'e' || peek == 'E') then
        pos += 1
        if !atEnd && (peek == '+' || peek == '-') then pos += 1
        while !atEnd && peek >= '0' && peek <= '9' do pos += 1
      Num(input.substring(start, pos))

    private def literal(text: String, value: J): J =
      if input.regionMatches(pos, text, 0, text.length) then
        pos += text.length
        value
      else fail(s"expected '$text'")
