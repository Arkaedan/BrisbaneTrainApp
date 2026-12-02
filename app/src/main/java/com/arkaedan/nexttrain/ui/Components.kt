package com.arkaedan.nexttrain.ui

import android.text.format.DateFormat
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arkaedan.nexttrain.data.Departure
import com.arkaedan.nexttrain.ui.theme.LocalStatusColors
import kotlinx.coroutines.delay

/** Current time in epoch seconds, ticking so countdowns stay accurate between feed refreshes. */
@Composable
fun rememberNowSeconds(): Long {
    val now by produceState(System.currentTimeMillis() / 1000) {
        while (true) {
            delay(5_000)
            value = System.currentTimeMillis() / 1000
        }
    }
    return now
}

@Composable
fun rememberIs24Hour(): Boolean = DateFormat.is24HourFormat(LocalContext.current)

/** The platform number, drawn large so it can be read at a glance. */
@Composable
fun PlatformBadge(platform: String?, size: Dp, modifier: Modifier = Modifier) {
    val label = platform ?: "?"
    Box(
        modifier = modifier
            .size(size)
            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(size / 5))
            .semantics { contentDescription = "Platform $label" },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (size >= 56.dp) {
                Text(
                    "PLATFORM",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.5.sp,
                )
            }
            Text(
                label,
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = (size.value * 0.48f).sp,
                fontWeight = FontWeight.Bold,
                lineHeight = (size.value * 0.5f).sp,
            )
        }
    }
}

@Composable
private fun LineDot(color: Color?) {
    Box(
        Modifier
            .size(10.dp)
            .background(color ?: MaterialTheme.colorScheme.outline, CircleShape),
    )
}

@Composable
fun DepartureRow(
    departure: Departure,
    now: Long,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val is24 = rememberIs24Hour()
    val status = LocalStatusColors.current
    val inactive = departure.status != Departure.Status.NORMAL
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .animateContentSize(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlatformBadge(departure.platform, 60.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    departure.destination,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (inactive) TextDecoration.LineThrough else null,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LineDot(departure.route?.let { Color(it.color) })
                    Spacer(Modifier.width(6.dp))
                    Text(
                        departure.route?.name ?: "Train",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                StatusText(departure, status.onTime, status.late)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    Format.countdown(departure.time, now, is24),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textDecoration = if (inactive) TextDecoration.LineThrough else null,
                )
                Text(
                    Format.clock(departure.time, is24),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (expanded) {
            val more = if (departure.nextStopsComplete) "" else ", …"
            Text(
                if (departure.nextStops.isEmpty()) "Stopping pattern not available yet"
                else "Stops at: " + departure.nextStops.joinToString(", ") + more,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 74.dp, top = 8.dp),
            )
        }
    }
}

@Composable
private fun StatusText(departure: Departure, onTime: Color, late: Color) {
    val (text, color) = when (departure.status) {
        Departure.Status.CANCELLED -> "Cancelled" to late
        Departure.Status.NOT_STOPPING -> "Not stopping here" to late
        Departure.Status.NORMAL -> {
            val d = Format.delay(departure.delaySeconds)
            val base = d?.text ?: "Scheduled"
            val label = if (departure.isExtra) "$base · Extra service" else base
            label to when {
                d == null -> MaterialTheme.colorScheme.onSurfaceVariant
                d.late -> late
                else -> onTime
            }
        }
    }
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Medium)
}

/** Single-line departure used in station cards on the home screen. */
@Composable
fun CompactDepartureRow(departure: Departure, now: Long, modifier: Modifier = Modifier) {
    val is24 = rememberIs24Hour()
    val status = LocalStatusColors.current
    val inactive = departure.status != Departure.Status.NORMAL
    val delay = Format.delay(departure.delaySeconds)
    Row(
        modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PlatformBadge(departure.platform, 36.dp)
        LineDot(departure.route?.let { Color(it.color) })
        Text(
            departure.destination,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textDecoration = if (inactive) TextDecoration.LineThrough else null,
            modifier = Modifier.weight(1f),
        )
        Text(
            Format.countdown(departure.time, now, is24),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            color = when {
                inactive -> status.late
                delay?.late == true -> status.late
                else -> MaterialTheme.colorScheme.onSurface
            },
            textDecoration = if (inactive) TextDecoration.LineThrough else null,
        )
    }
}

@Composable
fun FavouriteButton(isFavourite: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            if (isFavourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            contentDescription = if (isFavourite) "Remove from favourites" else "Add to favourites",
            tint = if (isFavourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun FeedStatusLine(state: FeedState, modifier: Modifier = Modifier) {
    val is24 = rememberIs24Hour()
    Column(modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        state.error?.let {
            Text(
                "Couldn't refresh: $it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
        }
        val updated = state.fetchedAt?.let { "Updated ${Format.clockWithSeconds(it, is24)} · " } ?: ""
        Text(
            "${updated}Live data: Translink (CC BY 4.0)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
