package com.miradio.podcast.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.miradio.podcast.data.local.EpisodeEntity
import com.miradio.podcast.data.local.PodcastEntity
import com.miradio.podcast.player.PlaybackUiState
import com.miradio.podcast.ui.PodcastDetailUiState
import com.miradio.podcast.ui.components.EpisodeRowItem

@Composable
fun PodcastDetailScreen(
    podcast: PodcastEntity?,
    episodes: List<EpisodeEntity>,
    detailState: PodcastDetailUiState,
    playbackState: PlaybackUiState,
    onToggleSubscription: (PodcastEntity) -> Unit,
    onRefreshFeed: () -> Unit,
    onPlayEpisode: (EpisodeEntity) -> Unit,
    onTogglePlayPause: () -> Unit,
    onDownloadEpisode: (EpisodeEntity) -> Unit,
    onToggleEpisodeCompleted: (EpisodeEntity) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (podcast == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    var hideCompleted by rememberSaveable { mutableStateOf(false) }
    var descriptionExpanded by rememberSaveable(podcast.collectionId) { mutableStateOf(false) }
    val visibleEpisodes = if (hideCompleted) {
        episodes.filter { !it.isCompleted }
    } else {
        episodes
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(modifier = Modifier.fillMaxWidth()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                shadowElevation = 8.dp,
                                modifier = Modifier.size(104.dp)
                            ) {
                                AsyncImage(
                                    model = podcast.artworkUrl,
                                    contentDescription = podcast.collectionName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Spacer(modifier = Modifier.width(16.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = podcast.collectionName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = podcast.artistName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(10.dp))

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (podcast.isSubscribed) {
                                        FilledTonalButton(
                                            onClick = { onToggleSubscription(podcast) }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.BookmarkAdded,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Suscrito")
                                        }
                                    } else {
                                        Button(
                                            onClick = { onToggleSubscription(podcast) }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.BookmarkBorder,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Suscribirse")
                                        }
                                    }

                                    Spacer(modifier = Modifier.width(6.dp))

                                    IconButton(onClick = onRefreshFeed) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = "Actualizar feed RSS"
                                        )
                                    }
                                }
                            }
                        }

                        if (podcast.description.isNotBlank()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateContentSize()
                                    .clickable { descriptionExpanded = !descriptionExpanded }
                            ) {
                                Text(
                                    text = podcast.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = if (descriptionExpanded) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (descriptionExpanded) "Ver menos" else "Ver más",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Episodios (${visibleEpisodes.size}/${episodes.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    FilterChip(
                        selected = hideCompleted,
                        onClick = { hideCompleted = !hideCompleted },
                        label = { Text("No escuchados") },
                        leadingIcon = if (hideCompleted) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null
                    )
                }

                if (detailState.isLoadingFeed) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Leyendo RSS...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (detailState.errorMessage != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = detailState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        items(
            items = visibleEpisodes,
            key = { it.guid }
        ) { episode ->
            val isCurrent = playbackState.currentEpisode?.guid == episode.guid
            EpisodeRowItem(
                episode = episode,
                isCurrentEpisode = isCurrent,
                isPlaying = isCurrent && playbackState.isPlaying,
                onPlayClick = {
                    if (isCurrent) {
                        onTogglePlayPause()
                    } else {
                        onPlayEpisode(episode)
                    }
                },
                onDownloadClick = { onDownloadEpisode(episode) },
                onToggleCompletedClick = { onToggleEpisodeCompleted(episode) }
            )
        }
    }
}
