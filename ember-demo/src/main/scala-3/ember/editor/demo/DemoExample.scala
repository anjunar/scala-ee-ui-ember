package ember.editor.demo

final case class DemoExample(
    id: String,
    label: String,
    eyebrow: String,
    title: String,
    description: String,
    markdown: String
)

object DemoExample:
  val all = Vector(
    DemoExample(
      "article",
      "Write an article",
      "THE EDITOR",
      "Room for good ideas.",
      "Write, structure and shape. Try Ember on a complete article.",
      """# Less distraction. More ideas.
        |
        |Good writing needs a clear thought and a place where it can grow.
        |This article is yours: select a sentence, format it, or just keep writing.
        |
        |## A good start
        |
        |Begin with what **matters** to you. The first draft may be *unfinished*.
        |Headings, paragraphs and lists take care of the structure.
        |
        |> To write is to get to know your own thoughts better.
        |
        |### Three small steps
        |
        |1. Pick an idea you would like to share.
        |2. Give it a structure that is easy to follow.
        |3. Read the text once more through the eyes of your readers.
        |
        |Find out more about the project on [GitHub](https://github.com/anjunar/scala-ee-ui-ember).
        |""".stripMargin
    ),
    DemoExample(
      "notes",
      "Notes & lists",
      "STRUCTURED TEXT",
      "Thoughts become a plan.",
      "Nested lists, quotes and quick notes, with an undo history of their own for this example.",
      """# A small team, a big idea
        |
        |## Our next week
        |
        |- Monday: collect ideas
        |  - Read the feedback from the team
        |  - Write down the most important questions
        |- Wednesday: share a first draft
        |- Friday: try it out together
        |
        |## Who does what
        |
        || Task | Who | Status |
        || --- | --- | :---: |
        || Collect ideas | Everyone | done |
        || Share the draft | Mia | open |
        |
        |## What we take away
        |
        |> Better to try one small step than to put off the perfect plan.
        |
        |**Tip:** In a list, Tab indents the item and Shift+Tab outdents it. In a table,
        |Tab moves to the next cell.
        |Press Escape and then Tab to leave the editor.
        |""".stripMargin
    ),
    DemoExample(
      "technical",
      "Code & media",
      "MORE THAN PLAIN TEXT",
      "Ideas need examples.",
      "Code blocks, links and images in one document. You edit image addresses and descriptions in a window of the viewport.",
      """# Hello, Ember.
        |
        |An editor is more than a text area. Here **content**, structure and interaction meet.
        |
        |## A small example
        |
        |```scala
        |val message = "Hello, world!"
        |println(message)
        |```
        |
        |`Ctrl+Z` takes you one step back. What you typed in one go stays together.
        |
        |## A picture says more
        |
        |![Abstract landscape in warm evening colors](./landscape.svg "Evening light")
        |
        |This image lives in the repository. Use **Edit image** to change its address, alt text and width.
        |
        |---
        |
        |Read on: [The Ember project](https://github.com/anjunar/scala-ee-ui-ember).
        |""".stripMargin
    ),
    DemoExample(
      "blank",
      "Empty document",
      "YOUR SPACE",
      "What would you like to write?",
      "A blank page for content of your own. Your changes stay when you switch between the examples.",
      "\n"
    )
  )
