package com.miradio.podcast.ui.components

import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.framework.CastButtonFactory
import com.miradio.R

@Composable
fun GoogleCastButton(
    modifier: Modifier = Modifier,
    isDarkMode: Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f
) {
    key(isDarkMode) {
        AndroidView(
            modifier = modifier.size(48.dp),
            factory = { context ->
                val themeRes = if (isDarkMode) R.style.Theme_MiRadio_Dark else R.style.Theme_MiRadio_Light
                val themedContext = ContextThemeWrapper(context, themeRes)
                MediaRouteButton(themedContext).apply {
                    contentDescription = context.getString(R.string.cast_button_description)
                    try {
                        CastButtonFactory.setUpMediaRouteButton(context.applicationContext, this)
                    } catch (_: Exception) {
                    }
                }
            }
        )
    }
}
