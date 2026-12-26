package com.ham78.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ham78.app.R

@Composable
internal fun RadioSky(height: Dp, modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.radio_sky), contentDescription = null,
        modifier = modifier.fillMaxWidth().height(height),
        contentScale = ContentScale.FillBounds
    )
}

@Composable
internal fun BrandLockup(modifier: Modifier = Modifier, large: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Image(
            painterResource(R.mipmap.ic_launcher_foreground), contentDescription = null,
            modifier = Modifier.size(if (large) 62.dp else 50.dp).clip(RoundedCornerShape(25))
        )
        Spacer(Modifier.width(if (large) 14.dp else 10.dp))
        val title = TextStyle(
            fontSize = if (large) 32.sp else 26.sp,
            fontWeight = FontWeight.Black, letterSpacing = (-0.8).sp
        )
        val stroke = with(LocalDensity.current) { 4.dp.toPx() }
        Box(Modifier.padding(2.dp)) {
            Text(
                "78HAM", modifier = Modifier.clearAndSetSemantics {}, maxLines = 1,
                style = title.copy(color = Color.White, drawStyle = Stroke(width = stroke, join = StrokeJoin.Round))
            )
            Text("78HAM", color = Color(0xFF49155B), style = title, maxLines = 1)
        }
    }
}
