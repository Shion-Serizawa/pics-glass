package shigo.sabera.picsglass.glass

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import shigo.sabera.picsglass.pics.PedestrianSignal
import shigo.sabera.picsglass.pics.SignalState
import shigo.sabera.picsglass.scan.CompanyNames
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * GlassScene をキャンバス用の画像タイルに描く。
 *
 * グラスは光学シースルーなので、黒は「何も出ない（透ける）」。
 * 広い面を明るく塗らず、線と文字で見せる。階調は 0..7 の8段。
 */
object GlassPainter {
    private object Id {
        const val HEADER = 0
        const val LEFT = 1
        const val RIGHT = 2
        const val FOOTER = 3
        const val BLINK = 4
        const val STATUS = 5
        const val BAR = 6
    }

    /*
     * タイルの配置。実効の転送は毎秒5〜6KBほどしかないので、
     * よく変わる部分（残りバー・点滅・状態行）は小さなタイルに分けて、変わった所だけ送る。
     * w*h*2 の合計は約30万バイトで、受信中の圧縮データぶんの余裕を残す。
     */
    private val HEADER = Box(16, 12, 544, 44)
    private val LAMP = Box(16, 64, 152, 176)
    private val BLINK = Box(16, 246, 152, 12)
    private val WORD = Box(184, 64, 376, 142)
    private val BAR = Box(184, 214, 376, 30)
    private val SECONDARY = Box(16, 268, 544, 34)
    private val STATUS = Box(16, 306, 544, 26)

    // どの画面もこの7枚（同じ id・位置・大きさ）だけを使う。画面を切り替えても
    // clearCanvas せず中身を差し替えるだけにする。消して大きさの違う画像を新しく置くと、
    // 受信し切るまでの間に未初期化の領域が横線として見えることがあるため。

    data class Box(val x: Int, val y: Int, val w: Int, val h: Int)

    /**
     * アンチエイリアスは切る。輪郭に中間の階調が並ぶと3bit RLEの連続区間が細切れになり、
     * 転送量が大きく増えるため（グラスはどのみち8階調）。
     */
    private const val ANTI_ALIAS = false

    private val bold: Typeface = Typeface.create(Typeface.SANS_SERIF, 700, false)
    private val black: Typeface = Typeface.create(Typeface.SANS_SERIF, 900, false)
    private val regular: Typeface = Typeface.create(Typeface.SANS_SERIF, 500, false)

    fun paint(scene: GlassScene): List<GrayTile> = when (scene) {
        is GlassScene.Signal -> paintSignal(scene)
        is GlassScene.Radar -> paintRadar(scene)
        is GlassScene.Message -> paintMessage(scene)
    }

    // ---------------------------------------------------------------- 信号

    private fun paintSignal(s: GlassScene.Signal): List<GrayTile> {
        val blinking = s.primary.state == SignalState.BLINK_GREEN && !s.stale
        val dim = if (s.stale) 3 else 0
        return listOf(
            tile(Id.HEADER, HEADER) {
                header(s.name, s.source.badge, nameLevel = 7 - dim)
            },
            tile(Id.LEFT, LAMP) {
                frame(0f, 0f, w, h, level = if (s.stale) 2 else 3)
                pedestrian(walking = s.primary.state != SignalState.RED, 0f, 0f, w, h, level = 7 - 4 * dim / 3)
            },
            // 青点滅は灯器の下のバーを点滅させる。灯器ごと送り直すより1/30ほどの転送量で済む
            tile(Id.BLINK, BLINK) {
                if (blinking && s.blinkOn) {
                    drawRoundRect(RectF(8f, 2f, w - 8f, h - 2f), 4f, 4f, fill(7))
                } else if (blinking) {
                    drawRoundRect(RectF(8f, 2f, w - 8f, h - 2f), 4f, 4f, stroke(level = 2, width = 2f))
                }
            },
            tile(Id.RIGHT, WORD) {
                val label = if (s.stale) "信号${s.primaryIndex} · 更新なし" else "歩行者信号 ${s.primaryIndex}"
                text(label, 4f, 24f, size = 22f, level = if (s.stale) 5 else 4, face = bold)
                val word = s.primary.state.glassWord
                val wordSize = fitSize(word, maxWidth = w - 8f, preferred = 104f, face = black)
                text(word, 0f, 34f + wordSize * 0.88f, size = wordSize, level = 7 - dim, face = black)
            },
            tile(Id.BAR, BAR) {
                remainingBar(s.primary.remaining, x = 4f, y = 8f, segW = 32f, segH = 14f, gap = 6f, level = 5 - dim)
            },
            tile(Id.FOOTER, SECONDARY) {
                val sec = s.secondary
                if (sec != null) {
                    val d = if (s.stale) 2 else 0
                    pedestrian(walking = sec.state != SignalState.RED, 0f, 0f, 22f, 32f, level = 5 - d, stroke = 0.9f)
                    val label = "信号${s.secondaryIndex}  ${sec.state.glassWord}"
                    text(label, 30f, 26f, size = 24f, level = 6 - d, face = bold)
                    val barX = 30f + paint(6, 24f, bold).measureText(label) + 18f
                    remainingBar(sec.remaining, x = barX, y = 12f, segW = 14f, segH = 10f, gap = 4f, level = 4 - d, showLabel = false)
                } else {
                    text("ほかの歩行者信号は受信していません", 0f, 24f, size = 20f, level = 3, face = regular)
                }
            },
            // 電波強度や周辺の台数は揺れて送り直しが増えるので、グラスには出さない（スマホ側に出す）
            tile(Id.STATUS, STATUS) {
                val status = buildList {
                    add(if (s.ageMs < 2_000) "受信中" else "${seconds(s.ageMs)}前に受信")
                    if (s.otherIntersections > 0) add("ほか${s.otherIntersections}交差点")
                }.joinToString("  ·  ")
                text(status, 0f, 20f, size = 18f, level = 3, face = regular)
                textRight("現地の信号を確認", w, 20f, size = 18f, level = 4, face = bold)
            },
        )
    }

    // ---------------------------------------------------------------- 周辺BLE

    private fun paintRadar(r: GlassScene.Radar): List<GrayTile> = listOf(
        tile(Id.HEADER, HEADER) { header("PICS 未検出 · 周辺をスキャン中", "BLE", nameLevel = 6) },
        tile(Id.LEFT, LAMP) {
            val cx = w / 2
            val cy = h / 2
            // 電波の輪。方角は分からないので向きのない同心円にする
            for ((i, radius) in listOf(46f, 60f, 72f).withIndex()) {
                circle(cx, cy, radius, level = 2 - i / 2, lineWidth = 2f)
            }
            val count = r.total.toString()
            val size = if (count.length >= 3) 48f else 64f
            textCenter(count, cx, cy + size * 0.30f, size = size, level = 7, face = black)
            textCenter("台", cx, cy + 36f, size = 16f, level = 5, face = bold)
        },
        tile(Id.BLINK, BLINK) {},
        tile(Id.RIGHT, WORD) {
            text("周辺のBLE（電波の強い順）", 4f, 22f, size = 20f, level = 4, face = bold)
            if (r.top.isEmpty()) {
                text("見つかりません", 4f, 84f, size = 28f, level = 4, face = bold)
            }
            r.top.take(3).forEachIndexed { i, device ->
                deviceRow(device, y = 32f + i * 36f, width = w)
            }
        },
        tile(Id.BAR, BAR) {
            val rest = r.total - r.top.size.coerceAtMost(3)
            if (rest > 0) text("ほか${rest}台", 52f, 22f, size = 20f, level = 3, face = regular)
        },
        tile(Id.FOOTER, SECONDARY) {
            val first = if (r.lastPicsName != null && r.lastPicsAgeMs != null) {
                "最後のPICS: ${r.lastPicsName}（${minutesOrSeconds(r.lastPicsAgeMs)}前）"
            } else {
                "高度化PICSの交差点に近づくと信号を表示します"
            }
            text(ellipsize(first, w, 21f, bold), 0f, 24f, size = 21f, level = 5, face = bold)
        },
        tile(Id.STATUS, STATUS) {
            text("テスト送信機のスマホを近づけても確認できます", 0f, 20f, size = 18f, level = 3, face = regular)
        },
    )

    private fun Canvas.deviceRow(device: RadarEntry, y: Float, width: Float) {
        // 携帯の電波表示のような4本棒。-100dBm〜-50dBm を 0〜4本に
        val bars = ((device.rssi + 100) / 12.5f).roundToInt().coerceIn(0, 4)
        for (b in 0 until 4) {
            val bh = 8f + b * 6f
            val left = 4f + b * 9f
            rect(left, y + 30f - bh, left + 6f, y + 30f, level = if (b < bars) 7 else 1)
        }
        val company = CompanyNames.of(device.manufacturerId)
        val label = device.name?.takeIf { it.isNotBlank() }
            ?: company?.let { "$it の機器" }
            ?: "名前なし"
        val label2 = ellipsize(label, maxWidth = width - 140f, size = 24f, face = bold)
        text(label2, 48f, y + 28f, size = 24f, level = 6, face = bold)
        textRight("${device.rssi}", width - 4f, y + 28f, size = 22f, level = 4, face = regular)
    }

    // ---------------------------------------------------------------- メッセージ

    private fun paintMessage(m: GlassScene.Message): List<GrayTile> = listOf(
        tile(Id.HEADER, HEADER) { header("PICS Glass", "停止", nameLevel = 5) },
        tile(Id.LEFT, LAMP) {},
        tile(Id.BLINK, BLINK) {},
        tile(Id.RIGHT, WORD) {
            val size = fitSize(m.title, maxWidth = w - 8f, preferred = 56f, face = black)
            text(m.title, 4f, 70f, size = size, level = 7, face = black)
        },
        tile(Id.BAR, BAR) {},
        tile(Id.FOOTER, SECONDARY) {
            text(ellipsize(m.body, w, 22f, bold), 0f, 24f, size = 22f, level = 4, face = bold)
        },
        tile(Id.STATUS, STATUS) {},
    )

    // ---------------------------------------------------------------- コマ送り

    /**
     * コマの枠。画像バッファ（380,000バイト）をコマの大きさのスロットに切って使うので、
     * w*h*2 の2枚ぶんが受信中のデータを足しても収まる大きさにする（544x168 → 365,568）。
     */
    val FRAME = Box(16, 8, 544, 168)

    // コマの下に並べるグラスの文字。id はキャンバスのテキスト要素 0..7
    private object TextId {
        const val BLINK = 0
        const val LINE1 = 1
        const val LINE2 = 2
    }

    private fun line1(text: String) = GlassText(TextId.LINE1, 16, 216, 544, 40, text)
    private fun line2(text: String) = GlassText(TextId.LINE2, 16, 296, 544, 40, text)

    fun paintFrame(scene: GlassScene): GlassFrame = when (scene) {
        is GlassScene.Signal -> frameSignal(scene)
        is GlassScene.Radar -> frameRadar(scene)
        is GlassScene.Message -> GlassFrame(
            tile(0, FRAME) {
                header("PICS Glass", "停止", nameLevel = 5)
                val size = fitSize(scene.title, maxWidth = w - 8f, preferred = 64f, face = black)
                text(scene.title, 0f, 124f, size = size, level = 7, face = black)
            },
            listOf(line1(scene.body)),
        )
    }

    private fun frameSignal(s: GlassScene.Signal): GlassFrame {
        val dim = if (s.stale) 3 else 0
        val image = tile(0, FRAME) {
            save()
            clipRect(0f, 0f, w, 40f)
            header(s.name, s.source.badge, nameLevel = 7 - dim)
            restore()
            frame(0f, 46f, 96f, 122f, level = if (s.stale) 2 else 3)
            pedestrian(walking = s.primary.state != SignalState.RED, 0f, 46f, 96f, 122f, level = 7 - 4 * dim / 3)
            val label = if (s.stale) "信号${s.primaryIndex} · 更新なし" else "歩行者信号 ${s.primaryIndex}"
            text(label, 112f, 66f, size = 20f, level = if (s.stale) 5 else 4, face = bold)
            val word = s.primary.state.glassWord
            val wordSize = fitSize(word, maxWidth = w - 120f, preferred = 64f, face = black)
            text(word, 110f, 130f, size = wordSize, level = 7 - dim, face = black)
            remainingBar(s.primary.remaining, x = 112f, y = 150f, segW = 30f, segH = 14f, gap = 6f, level = 5 - dim)
        }
        val blinking = s.primary.state == SignalState.BLINK_GREEN && !s.stale
        val texts = buildList {
            // 青点滅は、コマの下に置いた文字を出したり消したりして見せる
            if (blinking && s.blinkOn) add(GlassText(TextId.BLINK, 16, 178, 96, 36, "■■■"))
            val sec = s.secondary
            add(
                line1(
                    if (sec != null) "信号${s.secondaryIndex}  ${sec.state.glassWord}  ${remainingText(sec.remaining)}"
                    else "ほかの歩行者信号は受信していません",
                ),
            )
            val status = buildList {
                add(if (s.ageMs < 2_000) "受信中" else "${seconds(s.ageMs)}前に受信")
                if (s.otherIntersections > 0) add("ほか${s.otherIntersections}交差点")
                add("現地の信号を確認")
            }.joinToString(" · ")
            add(line2(status))
        }
        return GlassFrame(image, texts)
    }

    private fun frameRadar(r: GlassScene.Radar): GlassFrame {
        val image = tile(0, FRAME) {
            header("PICS 未検出 · 周辺をスキャン中", "BLE", nameLevel = 6)
            val cx = 60f
            val cy = 46f + 61f
            for ((i, radius) in listOf(38f, 50f, 60f).withIndex()) {
                circle(cx, cy, radius, level = 2 - i / 2, lineWidth = 2f)
            }
            val count = r.total.toString()
            val size = if (count.length >= 3) 40f else 52f
            textCenter(count, cx, cy + size * 0.30f, size = size, level = 7, face = black)
            textCenter("台", cx, cy + 32f, size = 14f, level = 5, face = bold)
            if (r.top.isEmpty()) {
                text("近くにBLE機器が見つかりません", 140f, 116f, size = 24f, level = 4, face = bold)
            }
            save()
            translate(140f, 0f)
            r.top.take(3).forEachIndexed { i, device ->
                deviceRow(device, y = 48f + i * 40f, width = w - 140f)
            }
            restore()
        }
        val rest = r.total - r.top.size.coerceAtMost(3)
        val first = if (r.lastPicsName != null && r.lastPicsAgeMs != null) {
            "最後のPICS: ${r.lastPicsName}（${minutesOrSeconds(r.lastPicsAgeMs)}前）"
        } else {
            "PICSの交差点に近づくと信号を表示"
        }
        return GlassFrame(
            image,
            listOf(
                line1(if (rest > 0) "ほか${rest}台 · $first" else first),
                line2("テスト送信機のスマホでも確認できます"),
            ),
        )
    }

    private fun remainingText(remaining: Int?): String {
        if (remaining == null) return "残り —"
        return "残り " + "■".repeat(remaining) + "□".repeat(PedestrianSignal.MAX_REMAINING - remaining)
    }

    /**
     * コマ送りのプレビュー。グラスの文字はグラス側の字形で描かれるので、ここでは
     * 近い大きさの文字で位置だけ再現する。
     */
    fun composeFrame(frame: GlassFrame): Bitmap {
        val bitmap = compose(listOf(frame.image)).copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(bitmap)
        for (t in frame.texts) {
            canvas.save()
            canvas.clipRect(t.x.toFloat(), t.y.toFloat(), (t.x + t.width).toFloat(), (t.y + t.height).toFloat())
            canvas.drawText(t.text, t.x.toFloat(), t.y + 28f, paint(6, 26f, regular))
            canvas.restore()
        }
        return bitmap
    }

    // ---------------------------------------------------------------- 部品

    private fun Canvas.header(title: String, badge: String, nameLevel: Int) {
        val w = width.toFloat()
        val badgePaint = paint(level = 5, size = 20f, face = bold)
        val badgeW = badgePaint.measureText(badge) + 20f
        val badgeRect = RectF(w - badgeW - 2f, 7f, w - 2f, 37f)
        drawRoundRect(badgeRect, 6f, 6f, stroke(level = 4, width = 2f))
        drawText(badge, badgeRect.left + 10f, 29f, badgePaint)

        val maxW = w - badgeW - 16f
        val size = fitSize(title, maxW, preferred = 34f, face = bold, min = 24f)
        text(ellipsize(title, maxW, size, bold), 0f, 34f, size = size, level = nameLevel, face = bold)
    }

    private fun Canvas.remainingBar(
        remaining: Int?,
        x: Float,
        y: Float,
        segW: Float,
        segH: Float,
        gap: Float,
        level: Int,
        showLabel: Boolean = true,
    ) {
        var left = x
        if (showLabel) {
            text("残り", left, y + segH / 2 + 7f, size = 20f, level = 4, face = bold)
            left += 50f
        }
        if (remaining == null) {
            text("—", left, y + segH / 2 + 8f, size = 24f, level = 4, face = bold)
            return
        }
        for (i in 0 until PedestrianSignal.MAX_REMAINING) {
            val l = left + i * (segW + gap)
            if (i < remaining) {
                rect(l, y, l + segW, y + segH, level)
            } else {
                drawRect(l + 1f, y + 1f, l + segW - 1f, y + segH - 1f, stroke(level = 2, width = 2f))
            }
        }
    }

    /**
     * 日本の歩行者用信号の絵柄。赤は直立、青は歩く人。
     * 色の出ないグラスでも形で区別できるようにする。座標は 100x160 の枠で設計して拡大する。
     */
    private fun Canvas.pedestrian(
        walking: Boolean,
        left: Float,
        top: Float,
        w: Float,
        h: Float,
        level: Int,
        stroke: Float = 1f,
    ) {
        val pad = minOf(16f, w * 0.08f)
        val scale = minOf((w - pad) / 100f, (h - pad) / 160f)
        save()
        translate(left + (w - 100f * scale) / 2, top + (h - 160f * scale) / 2)
        scale(scale, scale)
        val fill = Paint(if (ANTI_ALIAS) Paint.ANTI_ALIAS_FLAG else 0).apply {
            color = gray(level)
            style = Paint.Style.FILL
        }
        val limb = Paint(if (ANTI_ALIAS) Paint.ANTI_ALIAS_FLAG else 0).apply {
            color = gray(level)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        fun line(width: Float, vararg pts: Float) {
            limb.strokeWidth = width * stroke
            val path = Path().apply {
                moveTo(pts[0], pts[1])
                var i = 2
                while (i < pts.size) {
                    lineTo(pts[i], pts[i + 1]); i += 2
                }
            }
            drawPath(path, limb)
        }
        if (walking) {
            drawCircle(58f, 16f, 13f, fill)
            line(24f, 54f, 42f, 47f, 88f) // 胴
            line(12f, 55f, 46f, 72f, 66f, 80f, 86f) // 前の腕
            line(12f, 50f, 46f, 34f, 66f, 26f, 84f) // 後ろの腕
            line(15f, 47f, 92f, 64f, 118f, 70f, 148f) // 前の脚
            line(15f, 46f, 94f, 36f, 122f, 20f, 144f) // 後ろの脚
        } else {
            drawCircle(50f, 16f, 13f, fill)
            line(28f, 50f, 42f, 50f, 90f) // 胴
            line(11f, 35f, 44f, 31f, 92f) // 左腕
            line(11f, 65f, 44f, 69f, 92f) // 右腕
            line(15f, 43f, 94f, 43f, 148f) // 左脚
            line(15f, 57f, 94f, 57f, 148f) // 右脚
        }
        restore()
    }

    private fun Canvas.frame(left: Float, top: Float, w: Float, h: Float, level: Int) {
        drawRoundRect(RectF(left + 2f, top + 2f, left + w - 2f, top + h - 2f), 18f, 18f, stroke(level, 3f))
    }

    private fun Canvas.circle(cx: Float, cy: Float, r: Float, level: Int, lineWidth: Float) {
        drawCircle(cx, cy, r, stroke(level, lineWidth))
    }

    private fun Canvas.rect(l: Float, t: Float, r: Float, b: Float, level: Int) {
        drawRect(l, t, r, b, Paint().apply { color = gray(level) })
    }

    private fun Canvas.text(s: String, x: Float, baseline: Float, size: Float, level: Int, face: Typeface) {
        drawText(s, x, baseline, paint(level, size, face))
    }

    private fun Canvas.textRight(s: String, right: Float, baseline: Float, size: Float, level: Int, face: Typeface) {
        val p = paint(level, size, face).apply { textAlign = Paint.Align.RIGHT }
        drawText(s, right, baseline, p)
    }

    private fun Canvas.textCenter(s: String, cx: Float, baseline: Float, size: Float, level: Int, face: Typeface) {
        val p = paint(level, size, face).apply { textAlign = Paint.Align.CENTER }
        drawText(s, cx, baseline, p)
    }

    private fun paint(level: Int, size: Float, face: Typeface) = Paint(if (ANTI_ALIAS) Paint.ANTI_ALIAS_FLAG else 0).apply {
        color = gray(level)
        textSize = size
        typeface = face
    }

    private fun fill(level: Int) = Paint(if (ANTI_ALIAS) Paint.ANTI_ALIAS_FLAG else 0).apply { color = gray(level) }

    private fun stroke(level: Int, width: Float) = Paint(if (ANTI_ALIAS) Paint.ANTI_ALIAS_FLAG else 0).apply {
        color = gray(level)
        style = Paint.Style.STROKE
        strokeWidth = width
    }

    private fun fitSize(s: String, maxWidth: Float, preferred: Float, face: Typeface, min: Float = 40f): Float {
        val width = paint(7, preferred, face).measureText(s)
        return if (width <= maxWidth) preferred else max(min, preferred * maxWidth / width)
    }

    private fun ellipsize(s: String, maxWidth: Float, size: Float, face: Typeface): String {
        val p = paint(7, size, face)
        if (p.measureText(s) <= maxWidth) return s
        var end = s.length
        while (end > 1 && p.measureText(s.substring(0, end) + "…") > maxWidth) end--
        return s.substring(0, end) + "…"
    }

    private fun seconds(ms: Long) = "${ms / 1000}秒"

    private fun minutesOrSeconds(ms: Long) = if (ms < 60_000) "${ms / 1000}秒" else "${ms / 60_000}分"

    private fun gray(level: Int): Int = tone(level).let { Color.rgb(it, it, it) }

    private val Canvas.w: Float get() = width.toFloat()
    private val Canvas.h: Float get() = height.toFloat()

    private fun tile(id: Int, box: Box, draw: Canvas.() -> Unit): GrayTile {
        val bitmap = Bitmap.createBitmap(box.w, box.h, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLACK)
        Canvas(bitmap).draw()
        val argb = IntArray(box.w * box.h)
        bitmap.getPixels(argb, 0, box.w, 0, 0, box.w, box.h)
        bitmap.recycle()
        // 白黒しか描いていないので緑チャンネルを輝度とみなす
        val gray = ByteArray(argb.size) { ((argb[it] shr 8) and 0xFF).toByte() }
        return GrayTile(id, box.x, box.y, box.w, box.h, gray)
    }

    /** 送ったタイルを1枚の 576x360 に重ねたプレビュー。グラスと同じ8段に量子化して見せる */
    fun compose(tiles: List<GrayTile>, upscale: Int = 1): Bitmap {
        val argb = IntArray(GLASS_WIDTH * GLASS_HEIGHT) { Color.BLACK }
        for (t in tiles) {
            for (row in 0 until t.height) {
                for (col in 0 until t.width) {
                    val level = (t.pixels[row * t.width + col].toInt() and 0xFF) shr 5
                    val v = level * 255 / 7
                    argb[(t.y + row) * GLASS_WIDTH + t.x + col] = Color.rgb(v, v, v)
                }
            }
        }
        val bitmap = Bitmap.createBitmap(argb, GLASS_WIDTH, GLASS_HEIGHT, Bitmap.Config.ARGB_8888)
        if (upscale <= 1) return bitmap
        return Bitmap.createScaledBitmap(bitmap, GLASS_WIDTH * upscale, GLASS_HEIGHT * upscale, false)
    }
}
