package com.example.clocarmus.ui.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clocarmus.R
import com.example.clocarmus.ui.theme.InterFontFamily

@Composable
internal fun TrackInfoPanel(grid: PlayerGrid, track: TrackMenuEntry?, scroll: ScrollState, onClose: () -> Unit, filename: String? = null,
    filePath: String? = null, fileSizeBytes: Long? = null, podcasts: Boolean = false) {
    val content = trackInfoContent(track, filename, filePath, fileSizeBytes, podcasts = podcasts)
    PlayerBackButton(grid, onClose)
    CollectionsButton("Close", grid, 293f, onClick = onClose)
    GradientPanelBackground(grid.place(69f, 304f, 862f, 754f))
    Row(grid.place(69f, 326f, 862f, 50f), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.options_info_icon), null, Modifier.size((30f * grid.scale).dp))
        Spacer(Modifier.width((22f * grid.scale).dp))
        PlayerLabel(if (podcasts) "FILE INFO" else "TRACK INFO", Modifier.fillMaxHeight(), 28f * grid.scale, bold = true)
    }
    Column(grid.place(132f, 389f, 700f, 624f).verticalScroll(scroll)) {
        content.notice?.let {
            TagText(it, 34f * grid.scale, Color(0xffcccccc))
            Spacer(Modifier.height((40f * grid.scale).dp))
        }
        content.fields.forEach { (label, value) ->
            TagText(label, 34f * grid.scale, Color(0xffcccccc))
            val valueSize = if (label == "File path") 48f * 0.81f else 48f
            TagText(value ?: "Empty", valueSize * grid.scale, if (value == null) Color(0xffcccccc) else Color.White)
            Spacer(Modifier.height((33f * grid.scale).dp))
        }
    }
    TrackScrollbar(grid, scroll, top = 393f, height = 620f, centerX = 872.5f)
}

@Composable
private fun TagText(value: String, size: Float, color: Color) {
    Text(value, style = TextStyle(fontFamily = InterFontFamily, fontSize = size.sp,
        lineHeight = (size * 1.12f).sp, letterSpacing = 0.sp, color = color,
        platformStyle = PlatformTextStyle(includeFontPadding = false)))
}
