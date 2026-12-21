package com.example.sgfkifu

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.OutputStream
import kotlin.math.max

data class Point(val x: Int, val y: Int)

data class KoRecapture(
    val moveNumber: Int,
    val color: Stone,
    val recapturedAt: Point,
    val previousCaptureMove: Int
)

enum class Stone {
    EMPTY, BLACK, WHITE;
    fun opposite(): Stone = if (this == BLACK) WHITE else BLACK
}

data class SgfGame(
    val size: Int = 19,
    val blackName: String = "Black",
    val whiteName: String = "White",
    val blackRank: String = "",
    val whiteRank: String = "",
    val handicap: Int = 0,
    val setupBlack: List<Point> = emptyList(),
    val setupWhite: List<Point> = emptyList(),
    val moves: List<Pair<Stone, Point?>> = emptyList()
)

data class RenderedKifu(
    val bitmap: Bitmap,
    val koRecaptures: List<KoRecapture>,
    val totalBlackCaptures: Int,
    val totalWhiteCaptures: Int
)

object SgfParser {
    fun parse(sgf: String): SgfGame {
        val size = Regex("""SZ\[(\d+)\]""").find(sgf)?.groupValues?.get(1)?.toIntOrNull() ?: 19
        val pb = Regex("""PB\[(.*?)\]""").find(sgf)?.groupValues?.get(1)?.trim().orEmpty().ifEmpty { "Black" }
        val pw = Regex("""PW\[(.*?)\]""").find(sgf)?.groupValues?.get(1)?.trim().orEmpty().ifEmpty { "White" }
        val br = Regex("""BR\[(.*?)\]""").find(sgf)?.groupValues?.get(1)?.trim().orEmpty()
        val wr = Regex("""WR\[(.*?)\]""").find(sgf)?.groupValues?.get(1)?.trim().orEmpty()
        val ha = Regex("""HA\[(\d+)\]""").find(sgf)?.groupValues?.get(1)?.toIntOrNull() ?: 0

        fun parsePoints(tag: String): List<Point> {
            val block = Regex("""$tag((?:\[[a-z]{2}\])+)""").find(sgf)?.groupValues?.get(1) ?: return emptyList()
            return Regex("""\[([a-z]{2})\]""").findAll(block).mapNotNull { m ->
                coordToPoint(m.groupValues[1], size)
            }.toList()
        }

        val setupBlack = parsePoints("AB")
        val setupWhite = parsePoints("AW")

        val moves = mutableListOf<Pair<Stone, Point?>>()
        val moveRegex = Regex(""";([BW])\[([a-z]{0,2})\]""")
        for (match in moveRegex.findAll(sgf)) {
            val color = if (match.groupValues[1] == "B") Stone.BLACK else Stone.WHITE
            val raw = match.groupValues[2]
            val pt = if (raw.length == 2) coordToPoint(raw, size) else null
            moves += color to pt
        }

        return SgfGame(
            size = size,
            blackName = pb,
            whiteName = pw,
            blackRank = br,
            whiteRank = wr,
            handicap = ha,
            setupBlack = setupBlack,
            setupWhite = setupWhite,
            moves = moves
        )
    }

    private fun coordToPoint(coord: String, size: Int): Point? {
        if (coord.length != 2) return null
        val x = coord[0] - 'a'
        val y = coord[1] - 'a'
        return if (x in 0 until size && y in 0 until size) Point(x, y) else null
    }
}

object KifuRenderer {
    private val GO_COLS = listOf(
        "A", "B", "C", "D", "E", "F", "G", "H", "J", "K",
        "L", "M", "N", "O", "P", "Q", "R", "S", "T"
    )

    fun render(game: SgfGame, widthPx: Int = 1800): RenderedKifu {
        val n = game.size
        val board = Array(n) { Array(n) { Stone.EMPTY } }
        val moveNumGrid = Array(n) { Array<Int?>(n) { null } }

        for (p in game.setupBlack) board[p.y][p.x] = Stone.BLACK
        for (p in game.setupWhite) board[p.y][p.x] = Stone.WHITE

        val koRecaptures = mutableListOf<KoRecapture>()
        var blackCaptures = 0
        var whiteCaptures = 0
        val lastCaptureMoveAt = HashMap<Point, Int>()
        val historyHashes = HashSet<Int>()
        historyHashes += boardHash(board)

        game.moves.forEachIndexed { idx, (color, pt) ->
            val moveNumber = idx + 1
            if (pt == null) return@forEachIndexed

            board[pt.y][pt.x] = color
            moveNumGrid[pt.y][pt.x] = moveNumber

            val opp = color.opposite()
            val captured = mutableListOf<Point>()
            val visitedOpp = Array(n) { BooleanArray(n) }

            for (nb in neighbors(pt, n)) {
                if (board[nb.y][nb.x] == opp && !visitedOpp[nb.y][nb.x]) {
                    val (group, liberties) = collectGroup(board, nb, n)
                    visitedOpp.markAll(group)
                    if (liberties == 0) captured += group
                }
            }

            if (captured.isNotEmpty()) {
                for (c in captured) {
                    board[c.y][c.x] = Stone.EMPTY
                    moveNumGrid[c.y][c.x] = null
                }
                if (color == Stone.BLACK) blackCaptures += captured.size else whiteCaptures += captured.size

                if (captured.size == 1) {
                    val target = captured.first()
                    val prevMove = lastCaptureMoveAt[target]
                    val repeatedPosition = !historyHashes.add(boardHash(board))
                    if (prevMove == moveNumber - 1 || repeatedPosition) {
                        koRecaptures += KoRecapture(
                            moveNumber = moveNumber,
                            color = color,
                            recapturedAt = target,
                            previousCaptureMove = prevMove ?: (moveNumber - 1)
                        )
                    }
                    lastCaptureMoveAt[target] = moveNumber
                }
            } else {
                val (ownGroup, ownLibs) = collectGroup(board, pt, n)
                if (ownLibs == 0) {
                    for (g in ownGroup) {
                        board[g.y][g.x] = Stone.EMPTY
                        moveNumGrid[g.y][g.x] = null
                    }
                }
            }
        }

        val headerHeight = (widthPx * 0.085f).toInt()
        val sidePad = (widthPx * 0.06f).toInt()
        val gridSize = widthPx - sidePad * 2
        val cell = gridSize.toFloat() / (n - 1)

        val koText = if (koRecaptures.isEmpty()) {
            "Ko recaptures: none"
        } else {
            val items = koRecaptures.joinToString(", ") { k ->
                val side = if (k.color == Stone.BLACK) "B" else "W"
                val colLabel = GO_COLS.getOrElse(k.recapturedAt.x) { "${'A' + k.recapturedAt.x}" }
                val coord = "$colLabel${n - k.recapturedAt.y}"
                "#${k.moveNumber} ($side at $coord, re #${k.previousCaptureMove})"
            }
            "Ko recaptures: $items"
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(40, 40, 40)
            textSize = widthPx * 0.020f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val wrappedFooter = wrapText(koText, footerPaint, widthPx - sidePad * 2f)
        val lineHeight = footerPaint.textSize * 1.45f
        val footerHeight = max((widthPx * 0.06f).toInt(), ((wrappedFooter.size + 1) * lineHeight).toInt())
        val heightPx = headerHeight + gridSize + footerHeight

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(35, 35, 35)
            strokeWidth = max(2f, widthPx * 0.0014f)
            style = Paint.Style.STROKE
        }
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(35, 35, 35)
            style = Paint.Style.FILL
        }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = widthPx * 0.030f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        // 1. Player names ABOVE the board
        val bLabel = if (game.blackRank.isNotEmpty()) "${game.blackName} (${game.blackRank})" else game.blackName
        val wLabel = if (game.whiteRank.isNotEmpty()) "${game.whiteName} (${game.whiteRank})" else game.whiteName
        canvas.drawText(
            "▲ $bLabel   vs   △ $wLabel",
            widthPx / 2f,
            headerHeight * 0.65f,
            headerPaint
        )

        val originX = sidePad.toFloat()
        val originY = headerHeight.toFloat()

        // 2. Grid lines
        for (i in 0 until n) {
            val pos = i * cell
            canvas.drawLine(originX + pos, originY, originX + pos, originY + gridSize, linePaint)
            canvas.drawLine(originX, originY + pos, originX + gridSize, originY + pos, linePaint)
        }

        // 3. Half-size star points (hoshi)
        val starCoords = if (n == 19) listOf(3, 9, 15) else emptyList()
        val halfStarRadius = cell * 0.09f
        for (sy in starCoords) {
            for (sx in starCoords) {
                canvas.drawCircle(originX + sx * cell, originY + sy * cell, halfStarRadius, starPaint)
            }
        }

        // 4. Stones + move numbers
        val stoneRadius = cell * 0.46f
        val blackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(20, 20, 20)
            style = Paint.Style.FILL
        }
        val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val whiteBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(25, 25, 25)
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, cell * 0.04f)
        }
        val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        for (y in 0 until n) {
            for (x in 0 until n) {
                val stone = board[y][x]
                if (stone == Stone.EMPTY) continue
                val cx = originX + x * cell
                val cy = originY + y * cell

                if (stone == Stone.BLACK) {
                    canvas.drawCircle(cx, cy, stoneRadius, blackPaint)
                    numPaint.color = Color.WHITE
                } else {
                    canvas.drawCircle(cx, cy, stoneRadius, whitePaint)
                    canvas.drawCircle(cx, cy, stoneRadius, whiteBorder)
                    numPaint.color = Color.BLACK
                }

                val label = moveNumGrid[y][x]?.toString() ?: ""
                if (label.isNotEmpty()) {
                    val scale = if (label.length >= 3) 0.62f else 0.78f
                    numPaint.textSize = stoneRadius * scale
                    val textY = cy - (numPaint.descent() + numPaint.ascent()) / 2f
                    canvas.drawText(label, cx, textY, numPaint)
                }
            }
        }

        // 5. Ko recaptures BELOW the board
        val footerStartY = originY + gridSize + lineHeight
        wrappedFooter.forEachIndexed { i, line ->
            canvas.drawText(line, widthPx / 2f, footerStartY + i * lineHeight, footerPaint)
        }

        return RenderedKifu(bitmap, koRecaptures, blackCaptures, whiteCaptures)
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val words = text.split(" ")
        val lines = mutableListOf<String>()
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = candidate
            } else {
                if (current.isNotEmpty()) lines += current
                current = word
            }
        }
        if (current.isNotEmpty()) lines += current
        return lines
    }

    private fun neighbors(p: Point, n: Int): List<Point> = buildList {
        if (p.x > 0) add(Point(p.x - 1, p.y))
        if (p.x < n - 1) add(Point(p.x + 1, p.y))
        if (p.y > 0) add(Point(p.x, p.y - 1))
        if (p.y < n - 1) add(Point(p.x, p.y + 1))
    }

    private fun collectGroup(board: Array<Array<Stone>>, start: Point, n: Int): Pair<List<Point>, Int> {
        val color = board[start.y][start.x]
        val visited = Array(n) { BooleanArray(n) }
        val queue = ArrayDeque<Point>()
        val group = mutableListOf<Point>()
        val liberties = mutableSetOf<Point>()

        visited[start.y][start.x] = true
        queue.add(start)

        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            group += cur
            for (nb in neighbors(cur, n)) {
                when (board[nb.y][nb.x]) {
                    Stone.EMPTY -> liberties += nb
                    color -> if (!visited[nb.y][nb.x]) {
                        visited[nb.y][nb.x] = true
                        queue.add(nb)
                    }
                    else -> Unit
                }
            }
        }
        return group to liberties.size
    }

    private fun Array<BooleanArray>.markAll(points: List<Point>) {
        for (p in points) this[p.y][p.x] = true
    }

    private fun boardHash(board: Array<Array<Stone>>): Int {
        var h = 1
        for (row in board) {
            for (cell in row) {
                h = 31 * h + cell.ordinal
            }
        }
        return h
    }

    fun savePngToGallery(context: Context, bitmap: Bitmap, fileName: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$fileName.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SgfKifu")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out: OutputStream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }
}
