package pactboard.ui

import scalatags.Text.all.tag
import scalatags.generic.Modifier
import scalatags.text.Builder

/**
 * HTML5 semantic tags are not part of ScalaTags' base tag list, so they are
 * declared here once and reused through the whole UI layer.
 */
object Html:
  type Mod = Modifier[Builder]

  val main    = tag("main")
  val section = tag("section")
  val nav     = tag("nav")
  val aside   = tag("aside")
  val article = tag("article")
  val time    = tag("time")
