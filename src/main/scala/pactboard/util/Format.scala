package pactboard.util

import java.time.{Duration, Instant, ZoneOffset}
import java.time.format.DateTimeFormatter

/** Human-facing date and hash formatting shared by every screen. */
object Format:

  private val stampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm 'UTC'").withZone(ZoneOffset.UTC)

  private val dayFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneOffset.UTC)

  def stamp(instant: Instant): String = stampFormatter.format(instant)

  def day(instant: Instant): String = dayFormatter.format(instant)

  /** Clamped relative time: never "-1 days ago", never a raw ISO string. */
  def relative(instant: Instant, now: Instant = Instant.now()): String =
    val seconds = Duration.between(instant, now).getSeconds
    if seconds < 0 then "just now"
    else if seconds < 60 then "just now"
    else if seconds < 3600 then plural(seconds / 60, "minute") + " ago"
    else if seconds < 86_400 then plural(seconds / 3600, "hour") + " ago"
    else if seconds < 86_400 * 14 then plural(seconds / 86_400, "day") + " ago"
    else day(instant)

  def shortHash(hash: String): String = if hash.length <= 12 then hash else hash.take(12)

  def plural(count: Long, noun: String): String =
    s"$count $noun${if count == 1 then "" else "s"}"

  def pluralInt(count: Int, noun: String): String = plural(count.toLong, noun)

/** Numeric-aware ordering so provider versions read 1.2.0 < 1.10.0. */
object VersionOrdering extends Ordering[String]:
  override def compare(a: String, b: String): Int =
    val left = a.split("[.-]").toList
    val right = b.split("[.-]").toList
    val length = math.max(left.length, right.length)
    var index = 0
    var result = 0
    while index < length && result == 0 do
      result = (left.lift(index), right.lift(index)) match
        case (Some(x), Some(y)) => compareSegment(x, y)
        case (Some(_), None)    => 1
        case (None, Some(_))    => -1
        case (None, None)       => 0
      index += 1
    result

  private def compareSegment(a: String, b: String): Int =
    (a.toLongOption, b.toLongOption) match
      case (Some(x), Some(y)) => x.compareTo(y)
      case (Some(_), None)    => 1
      case (None, Some(_))    => -1
      case (None, None)       => a.compareToIgnoreCase(b)
