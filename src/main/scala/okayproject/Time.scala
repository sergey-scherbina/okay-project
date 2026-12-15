package okayproject

/** UTC timestamps without java.time, so the code behaves the same on the JVM
  * and on Scala Native.
  */
object Time:
  def nowIso(): String = isoFromEpochSeconds(System.currentTimeMillis() / 1000L)

  def isoFromEpochSeconds(epoch: Long): String =
    val days = Math.floorDiv(epoch, 86400L)
    val secondOfDay = Math.floorMod(epoch, 86400L)
    val (year, month, day) = civilFromDays(days)
    val hour = (secondOfDay / 3600).toInt
    val minute = ((secondOfDay % 3600) / 60).toInt
    val second = (secondOfDay % 60).toInt
    f"$year%04d-$month%02d-$day%02dT$hour%02d:$minute%02d:$second%02dZ"

  /** Parses the `YYYY-MM-DDTHH:MM:SSZ` form written by `nowIso`. */
  def epochFromIso(value: String): Option[Long] =
    val ok = value.length == 20 && value(4) == '-' && value(7) == '-' && value(10) == 'T' &&
      value(13) == ':' && value(16) == ':' && value(19) == 'Z'
    if !ok then None
    else
      for
        year <- value.substring(0, 4).toLongOption
        month <- value.substring(5, 7).toIntOption
        day <- value.substring(8, 10).toIntOption
        hour <- value.substring(11, 13).toLongOption
        minute <- value.substring(14, 16).toLongOption
        second <- value.substring(17, 19).toLongOption
      yield daysFromCivil(year, month, day) * 86400L + hour * 3600L + minute * 60L + second

  private def daysFromCivil(year: Long, month: Int, day: Int): Long =
    val y = if month <= 2 then year - 1 else year
    val era = Math.floorDiv(y, 400L)
    val yoe = y - era * 400L
    val mp = (month + 9) % 12
    val doy = (153L * mp + 2L) / 5L + day - 1L
    val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
    era * 146097L + doe - 719468L

  /** Howard Hinnant's days-from-civil inverse. */
  private def civilFromDays(days: Long): (Long, Int, Int) =
    val z = days + 719468L
    val era = Math.floorDiv(z, 146097L)
    val doe = z - era * 146097L
    val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
    val yearOfEra = yoe + era * 400L
    val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
    val mp = (5L * doy + 2L) / 153L
    val day = (doy - (153L * mp + 2L) / 5L + 1L).toInt
    val month = (mp + (if mp < 10L then 3L else -9L)).toInt
    val year = yearOfEra + (if month <= 2 then 1L else 0L)
    (year, month, day)
