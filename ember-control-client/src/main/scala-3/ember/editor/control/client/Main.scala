package ember.editor.control.client

/** The program that the JAR of `ember-control` has for the browser. */
object Main:
  def main(args: Array[String]): Unit = MarkdownIsland.define()
