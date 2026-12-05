package shigo.sabera.picsglass.glass

/** グラスへの描き方 */
enum class RenderMode(val label: String) {
    /**
     * 動画のコマとして送る（既定）。グラスはコマを受け取り切ってから切り替えるので、
     * 送っている途中の絵が見えない。コマに入らない行はグラスの文字で出す。
     */
    FRAMES("コマ送り"),

    /** 画像を7枚のタイルに分けて、変わった所だけ送る。送っている間はその部分が乱れる */
    TILES("タイル"),
}

/** グラスの文字で出す1行。グラスが自分の字形で描くので、画像より軽く、乱れない */
data class GlassText(val id: Int, val x: Int, val y: Int, val width: Int, val height: Int, val text: String)

/**
 * コマ送りの1画面。[image] は startCanvasAnimation で宣言する枠と同じ位置・大きさ。
 * [texts] はコマの外に並べる行で、点滅もここで切り替える（コマを送り直すと重いため）。
 */
data class GlassFrame(val image: GrayTile, val texts: List<GlassText>)
