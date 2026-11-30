package top.zainzh.rearscreen.platform.mods

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout

/** A physical-window shade above the Mod's movable/rotatable content viewport. */
internal class ModRearSceneFrame(context: Context, content: View) : FrameLayout(context) {
    private val shade = View(context).apply {
        setBackgroundColor(Color.BLACK)
        visibility = INVISIBLE
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    init {
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(shade, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun setProximityBlackout(active: Boolean) {
        shade.visibility = if (active) VISIBLE else INVISIBLE
    }
}
