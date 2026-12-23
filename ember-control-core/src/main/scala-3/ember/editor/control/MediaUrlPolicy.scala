package ember.editor.control

/** Synchronous in both SSR and the browser. Implementations may restrict media routes. */
trait MediaUrlPolicy {
  def resolve(src: String): Option[MediaReference]

  /** A regular expression that says the same, if there is one. The program in the browser asks it
    * of the author of a page that runs on a server; without one it lets every picture of the site
    * through, and the page refuses the text.
    */
  def pattern: Option[String] = None
}

object MediaUrlPolicy {
  val internal: MediaUrlPolicy = new MediaUrlPolicy {
    def resolve(src: String): Option[MediaReference] =
      Option.when(InternalImageUrl.valid(src))(MediaReference(src))
  }

  /** Pictures of this site whose address the regular expression `addresses` matches as a whole, as
    * those of the application's media store do.
    */
  def matching(addresses: String): MediaUrlPolicy = new MediaUrlPolicy {
    private val address                  = addresses.r
    override val pattern: Option[String] = Some(addresses)

    def resolve(src: String): Option[MediaReference] =
      Option.when(InternalImageUrl.valid(src) && address.matches(src))(MediaReference(src))
  }

  private[editor] def checked(policy: MediaUrlPolicy, src: String): Option[MediaReference] =
    if (!InternalImageUrl.valid(src)) None
    else
      policy
        .resolve(src)
        .filter(value => InternalImageUrl.valid(value.src) && value.mediaId.forall(_.trim.nonEmpty))

  private[editor] def image(
      policy: MediaUrlPolicy,
      value: ImageReference
  ): Option[ImageReference] =
    checked(policy, value.src)
      .filter(ref => ref.mediaId.isEmpty || value.mediaId.isEmpty || ref.mediaId == value.mediaId)
      .map(ref => value.copy(src = ref.src, mediaId = ref.mediaId.orElse(value.mediaId)).validated)
}
