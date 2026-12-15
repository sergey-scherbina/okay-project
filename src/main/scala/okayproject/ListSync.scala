package okayproject

/** Keeps backlog/sprint checklist items in step with a document's lifecycle.
  *
  * Each update is a separate `doc.put` event: the close and the checklist edit
  * are not one atomic event, but every step stays visible in the history.
  */
object ListSync:
  final case class Update(list: Doc, body: String, checked: Boolean)

  def updates(
      lists: Vector[Doc],
      known: Set[String],
      docId: String,
      checked: Boolean
  ): Vector[Update] =
    lists.flatMap { list =>
      Checklist.parse(list.body, known).find(_.ref.contains(docId)) match
        case Some(item) if item.checked != checked =>
          Checklist
            .setChecked(list.body, docId, checked, known)
            .toOption
            .map(body => Update(list, body, checked))
        case _ => None
    }
