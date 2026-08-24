package app.diandu

import android.accessibilityservice.AccessibilityService
import android.graphics.RectF
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** One piece of on-screen text with a screen-coordinate rectangle per character (null if unavailable/off-screen). */
class TextRun(val text: String, val rects: Array<RectF?>)

/** A tappable character position: run + index within the run's text. */
data class CharRef(val run: Int, val index: Int)

class ScreenSnapshot(val runs: List<TextRun>) {
    /** All Chinese characters that have on-screen rectangles, in reading order (top→bottom, left→right). */
    val order: List<CharRef> = buildList {
        val runOrder = runs.indices.sortedWith(compareBy(
            { runs[it].rects.firstOrNull { r -> r != null }?.top ?: Float.MAX_VALUE },
            { runs[it].rects.firstOrNull { r -> r != null }?.left ?: Float.MAX_VALUE },
        ))
        for (r in runOrder) {
            val run = runs[r]
            for (i in run.text.indices) {
                if (run.rects[i] != null && Dictionary.isChinese(run.text[i])) add(CharRef(r, i))
            }
        }
    }

    /** The Chinese character whose rectangle contains (or is within [slopPx] of) the screen point. */
    fun hitTest(x: Float, y: Float, slopPx: Float): CharRef? {
        var best: CharRef? = null
        var bestDist = slopPx
        for (ref in order) {
            val rect = runs[ref.run].rects[ref.index] ?: continue
            if (rect.contains(x, y)) return ref
            val dx = maxOf(rect.left - x, 0f, x - rect.right)
            val dy = maxOf(rect.top - y, 0f, y - rect.bottom)
            val dist = maxOf(dx, dy)
            if (dist < bestDist) { bestDist = dist; best = ref }
        }
        return best
    }
}

object ScreenScanner {

    /** Walks the accessibility node tree of all visible app windows and collects
     *  Chinese text with per-character screen locations. */
    fun scan(service: AccessibilityService): ScreenSnapshot {
        val runs = ArrayList<TextRun>()
        val windows = try { service.windows } catch (_: Exception) { emptyList<AccessibilityWindowInfo>() }
        // service.windows is ordered top-most first; keep that order so hit-tests
        // prefer content that is drawn on top.
        Log.i(TAG, "scanning ${windows.size} windows")
        for (w in windows) {
            if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
            if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
            val root = w.root
            Log.i(TAG, "window type=${w.type} pkg=${root?.packageName} root=${root != null}")
            if (root == null) continue
            collect(root, runs, 0)
        }
        if (runs.isEmpty()) {
            Log.i(TAG, "no runs from windows, falling back to rootInActiveWindow " +
                "(pkg=${service.rootInActiveWindow?.packageName})")
            service.rootInActiveWindow?.let { collect(it, runs, 0) }
        }
        return ScreenSnapshot(runs)
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<TextRun>, depth: Int) {
        if (depth > 80 || out.size > 400) return
        if (!node.isVisibleToUser) return
        val text = node.text
        if (!text.isNullOrEmpty() && Dictionary.hasChinese(text)) {
            val rects = fetchCharRects(node, text.length)
            Log.i(TAG, "chinese node '${text.take(12)}' class=${node.className} " +
                "extraDataKeys=${node.availableExtraData} rects=${rects?.count { it != null } ?: "none"}")
            rects?.let { out.add(TextRun(text.toString(), it)) }
        }
        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
            collect(child, out, depth + 1)
        }
    }

    @Suppress("DEPRECATION")
    private fun fetchCharRects(node: AccessibilityNodeInfo, length: Int): Array<RectF?>? {
        val key = AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY
        if (node.availableExtraData?.contains(key) != true) return null
        val all = arrayOfNulls<RectF>(length)
        var any = false
        var start = 0
        while (start < length) {
            val chunk = minOf(CHUNK, length - start)
            val args = Bundle().apply {
                putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, start)
                putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, chunk)
            }
            val ok = try { node.refreshWithExtraData(key, args) } catch (_: Exception) { false }
            if (!ok) break
            val arr = node.extras.getParcelableArray(key) ?: break
            for (i in arr.indices) {
                if (start + i >= length) break
                (arr[i] as? RectF)?.let { all[start + i] = it; any = true }
            }
            start += chunk
        }
        return if (any) all else null
    }

    private const val CHUNK = 400
    private const val TAG = ReaderService.TAG
}
