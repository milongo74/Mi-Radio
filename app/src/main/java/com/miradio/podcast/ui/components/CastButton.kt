package com.miradio.podcast.ui.components

import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.framework.CastButtonFactory
import com.miradio.R

@Composable
fun GoogleCastButton(modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier.size(48.dp),
        factory = { context ->
            val themedContext = ContextThemeWrapper(context, R.style.Theme_MiRadio)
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
