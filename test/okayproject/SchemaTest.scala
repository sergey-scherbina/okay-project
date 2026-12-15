package okayproject

/** Validates sample events against the generated schema with a small
  * validator for the subset of JSON Schema the schema actually uses.
  */
class SchemaTest extends munit.FunSuite:
  private val schema = Schema.document

  private def event(tpe: String, data: J, seq: Long = 0): J =
    Codec.eventToJson(Event(seq, "2026-01-01T00:00:00Z", "test", tpe, data, ""))

  private val samples: Vector[(String, J)] = Vector(
    "project.init" -> J.obj("name" -> J.str("demo")),
    "project.rename" -> J.obj("name" -> J.str("renamed")),
    "repo.add" -> J.obj(
      "repo" -> J.str("api"),
      "path" -> J.str("api"),
      "kind" -> J.str("git"),
      "url" -> J.str("https://example.test/api.git"),
      "defaultBranch" -> J.str("main")
    ),
    "repo.remove" -> J.obj("repo" -> J.str("api")),
    "worktree.add" -> J.obj(
      "worktree" -> J.str("w1"),
      "repo" -> J.str("api"),
      "path" -> J.str("wt"),
      "branch" -> J.str("feature/x"),
      "purpose" -> J.str("login")
    ),
    "worktree.retarget" -> J.obj("worktree" -> J.str("w1"), "branch" -> J.str("feature/y")),
    "worktree.remove" -> J.obj("worktree" -> J.str("w1")),
    "task.open" -> J.obj(
      "task" -> J.str("t1"),
      "title" -> J.str("T"),
      "worktree" -> J.str("w1"),
      "parent" -> J.str("t0")
    ),
    "task.close" -> J.obj("task" -> J.str("t1"), "outcome" -> J.str("done")),
    "session.start" -> J.obj(
      "session" -> J.str("s1"),
      "agent" -> J.str("claude"),
      "task" -> J.str("t1")
    ),
    "session.end" -> J.obj("session" -> J.str("s1"), "summary" -> J.str("ok")),
    "session.focus" -> J.obj("session" -> J.str("s1"), "task" -> J.str("t1")),
    "note.add" -> J.obj(
      "note" -> J.str("n1"),
      "text" -> J.str("hello"),
      "tags" -> J.arr(J.str("a"), J.str("b")),
      "scope" -> J.str("x")
    ),
    "doc.put" -> J.obj(
      "doc" -> J.str("d1"),
      "kind" -> J.str("issue"),
      "title" -> J.str("D"),
      "path" -> J.str("issues/d1.md"),
      "body" -> J.str("body")
    ),
    "doc.close" -> J.obj("doc" -> J.str("d1"), "outcome" -> J.str("done")),
    "doc.reopen" -> J.obj("doc" -> J.str("d1")),
    "doc.archive" -> J.obj("doc" -> J.str("d1")),
    "task.claim" -> J.obj("task" -> J.str("t1"), "agent" -> J.str("claude"), "force" -> J.bool(true)),
    "task.heartbeat" -> J.obj(
      "task" -> J.str("t1"),
      "agent" -> J.str("claude"),
      "progress" -> J.str("tests written"),
      "next" -> J.str("implement")
    ),
    "task.release" -> J.obj("task" -> J.str("t1"), "reason" -> J.str("stale")),
    "state.patch" -> J.obj("patch" -> J.obj("step" -> J.str("build"), "old" -> J.Null)),
    "state.reset" -> J.obj(),
    "doc.append" -> J.obj("doc" -> J.str("d1"), "text" -> J.str("more"))
  )

  test("the schema covers every event type") {
    val defined = schema.field("$defs") match
      case Some(J.Obj(fields)) => fields.map(_._1).toSet
      case _                   => Set.empty[String]
    assertEquals(defined, Schema.eventTypes.toSet)
  }

  test("every $ref resolves") {
    def refs(j: J): Vector[String] = j match
      case J.Arr(items) => items.flatMap(refs)
      case J.Obj(fields) =>
        fields.flatMap { case (key, value) =>
          if key == "$ref" then
            value match
              case J.Str(ref) => Vector(ref)
              case _          => Vector.empty
          else refs(value)
        }
      case _ => Vector.empty
    val all = refs(schema)
    assert(all.nonEmpty)
    all.foreach(ref => assert(resolve(schema, ref).isDefined, ref))
  }

  test("the schema survives a render/parse round trip") {
    assertEquals(J.parse(J.render(schema)), Right(schema))
    assertEquals(J.parse(J.renderPretty(schema)), Right(schema))
  }

  samples.foreach { case (tpe, data) =>
    test(s"$tpe validates") {
      assertEquals(validate(schema, event(tpe, data), schema), Vector.empty)
    }
  }

  test("a missing required field is rejected") {
    assert(validate(schema, event("project.init", J.obj()), schema).nonEmpty)
  }

  test("an unknown event type is rejected") {
    assert(validate(schema, event("mystery.event", J.obj()), schema).nonEmpty)
  }

  test("a negative seq is rejected") {
    assert(validate(schema, event("project.init", J.obj("name" -> J.str("x")), seq = -1), schema).nonEmpty)
  }

  test("an extra envelope field is rejected") {
    val withExtra = event("project.init", J.obj("name" -> J.str("x"))) match
      case J.Obj(fields) => J.Obj(fields :+ ("extra" -> J.str("x")))
      case other         => other
    assert(validate(schema, withExtra, schema).nonEmpty)
  }

  // -------------------------------------------------- a tiny JSON Schema check

  private def validate(schema: J, instance: J, root: J, path: String = "$"): Vector[String] =
    schema.field("$ref") match
      case Some(J.Str(ref)) =>
        resolve(root, ref) match
          case Some(target) => validate(target, instance, root, path)
          case None         => Vector(s"$path: unresolved ref $ref")
      case _ =>
        val errors = Vector.newBuilder[String]
        schema.strField("type").foreach { expected =>
          if !typeOk(expected, instance) then
            errors += s"$path: expected $expected, got ${kindOf(instance)}"
        }
        schema.field("enum").foreach {
          case J.Arr(allowed) if !allowed.contains(instance) =>
            errors += s"$path: not one of the allowed values"
          case _ => ()
        }
        schema.field("const").foreach { expected =>
          if expected != instance then errors += s"$path: expected ${J.render(expected)}"
        }
        schema.arrField("required").foreach { required =>
          required.collect { case J.Str(key) => key }.foreach { key =>
            if instance.field(key).isEmpty then errors += s"$path: missing required '$key'"
          }
        }
        schema.field("properties").foreach {
          case J.Obj(fields) =>
            fields.foreach { case (key, subschema) =>
              instance.field(key).foreach(value => errors ++= validate(subschema, value, root, s"$path.$key"))
            }
          case _ => ()
        }
        schema.boolField("additionalProperties").foreach { allowed =>
          if !allowed then
            val known = schema.field("properties") match
              case Some(J.Obj(fields)) => fields.map(_._1).toSet
              case _                   => Set.empty[String]
            instance match
              case J.Obj(fields) =>
                fields.map(_._1).filterNot(known).foreach(key => errors += s"$path: unexpected '$key'")
              case _ => ()
        }
        schema.field("items").foreach { itemSchema =>
          instance match
            case J.Arr(items) =>
              items.zipWithIndex.foreach { case (item, index) =>
                errors ++= validate(itemSchema, item, root, s"$path[$index]")
              }
            case _ => ()
        }
        schema.arrField("oneOf").foreach { branches =>
          val matches = branches.count(branch => validate(branch, instance, root, path).isEmpty)
          if matches != 1 then errors += s"$path: expected exactly one oneOf branch, matched $matches"
        }
        schema.arrField("anyOf").foreach { branches =>
          val matches = branches.count(branch => validate(branch, instance, root, path).isEmpty)
          if matches == 0 then errors += s"$path: no anyOf branch matched"
        }
        schema.longField("minLength").foreach { minimum =>
          instance match
            case J.Str(value) if value.length < minimum => errors += s"$path: shorter than $minimum"
            case _                                      => ()
        }
        schema.longField("minimum").foreach { minimum =>
          instance match
            case J.Num(raw) if raw.toLongOption.exists(_ < minimum) => errors += s"$path: below $minimum"
            case _                                                 => ()
        }
        errors.result()

  private def resolve(root: J, ref: String): Option[J] =
    if !ref.startsWith("#/") then None
    else
      ref.drop(2).split("/").foldLeft(Option(root)) { (current, part) =>
        val key = part.replace("~1", "/").replace("~0", "~")
        current.flatMap(_.field(key))
      }

  private def typeOk(expected: String, j: J): Boolean = expected match
    case "object"  => j.isInstanceOf[J.Obj]
    case "array"   => j.isInstanceOf[J.Arr]
    case "string"  => j.isInstanceOf[J.Str]
    case "integer" => j match { case J.Num(raw) => raw.toLongOption.isDefined; case _ => false }
    case "number"  => j.isInstanceOf[J.Num]
    case "boolean" => j.isInstanceOf[J.Bool]
    case "null"    => j == J.Null
    case _         => true

  private def kindOf(j: J): String = j match
    case J.Null    => "null"
    case _: J.Bool => "boolean"
    case _: J.Num  => "number"
    case _: J.Str  => "string"
    case _: J.Arr  => "array"
    case _: J.Obj  => "object"
