package okayproject

/** The checklists inside backlog.md and sprint.md.
  *
  * An item is a markdown task line. The first token after the checkbox is a
  * document id when it names one, so an item points at an issue or spec:
  *
  * {{{
  * - [ ] login-loop  Login redirect loop
  * - [x] auth-model  Auth model
  * }}}
  *
  * The list lives in the document body; these helpers only rewrite lines.
  */
object Checklist:
  final case class Item(checked: Boolean, ref: Option[String], text: String):
    def marker: String = if checked then "[x]" else "[ ]"

  private val ItemLine = """^(\s*[-*]\s+)\[([ xX])\]\s+(.*)$""".r

  private def tokenOf(rest: String): String = rest.trim.takeWhile(c => !c.isWhitespace)

  private def refOf(rest: String, known: Set[String]): Option[String] =
    val token = tokenOf(rest)
    if known.contains(token) then Some(token) else None

  def parse(body: String, known: Set[String]): Vector[Item] =
    body.split("\n", -1).toVector.flatMap {
      case ItemLine(_, mark, rest) =>
        val ref = refOf(rest, known)
        val text = ref.fold(rest.trim)(r => rest.trim.drop(r.length).trim)
        Some(Item(mark.trim.equalsIgnoreCase("x"), ref, text))
      case _ => None
    }

  /** Appends an unchecked item unless the reference is already listed. */
  def add(body: String, ref: String, text: String, known: Set[String]): String =
    if parse(body, known).exists(_.ref.contains(ref)) then body
    else
      val line = s"- [ ] $ref  $text".stripTrailing
      val lines = body.split("\n", -1).toVector
      val insertAt = lines.lastIndexWhere(_.trim.nonEmpty) + 1
      val updated =
        if insertAt <= 0 then lines.filter(_.nonEmpty) :+ line
        else lines.take(insertAt) ++ Vector(line) ++ lines.drop(insertAt)
      updated.mkString("\n")

  def setChecked(body: String, ref: String, checked: Boolean, known: Set[String]): Either[String, String] =
    if !parse(body, known).exists(_.ref.contains(ref)) then Left(s"'$ref' is not in the list")
    else
      val mark = if checked then "x" else " "
      val updated = body.split("\n", -1).toVector.map {
        case line @ ItemLine(prefix, _, rest) if refOf(rest, known).contains(ref) =>
          s"$prefix[$mark] $rest"
        case line => line
      }
      Right(updated.mkString("\n"))

  def remove(body: String, ref: String, known: Set[String]): Either[String, String] =
    if !parse(body, known).exists(_.ref.contains(ref)) then Left(s"'$ref' is not in the list")
    else
      val updated = body.split("\n", -1).toVector.filterNot {
        case ItemLine(_, _, rest) => refOf(rest, known).contains(ref)
        case _                    => false
      }
      Right(updated.mkString("\n"))
