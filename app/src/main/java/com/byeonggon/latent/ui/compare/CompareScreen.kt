package com.byeonggon.latent.ui.compare

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.byeonggon.latent.R
import com.byeonggon.latent.appContainer
import com.byeonggon.latent.data.db.FLAG_PICKED
import com.byeonggon.latent.data.db.FLAG_REJECTED
import com.byeonggon.latent.data.db.MediaItemEntity
import com.byeonggon.latent.data.db.MediaKind
import com.byeonggon.latent.ui.common.SafeInsets
import com.byeonggon.latent.ui.common.ZoomableBox
import com.byeonggon.latent.ui.common.rememberFittedModel
import com.byeonggon.latent.ui.common.rememberMediaModel
import com.byeonggon.latent.ui.common.rememberThumbnailModel
import com.byeonggon.latent.ui.common.rememberWindowLayout
import com.byeonggon.latent.ui.common.rememberZoomState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The thumbnail shown under a photo until the photo is drawn for its place: named for the tests. */
internal const val COMPARE_THUMBNAIL = "compare_thumbnail"

/** The most photos that are set side by side with their stars: more would be too small to tell apart. */
const val MOST_COMPARED = 4

/**
 * The most photos looked over at once, to be narrowed down to those worth comparing: three across and four down on
 * a phone held upright. A choice, not a measurement.
 */
const val MOST_SURVEYED = 12

/** How many of [count] photos stand in a row; [wide] is a window wider than it is tall enough for tabs at its side. */
internal fun photosAcross(count: Int, wide: Boolean): Int = when {
    count <= 1 -> 1
    // Two stand side by side where the window is wide, one above the other where it is tall.
    count == 2 -> if (wide) 2 else 1
    count <= 4 -> 2
    count <= 6 -> if (wide) 3 else 2
    count <= 9 -> 3
    else -> if (wide) 4 else 3
}

class CompareViewModel(application: Application) : AndroidViewModel(application) {
    private val mediaDao = application.appContainer.database.mediaDao()

    /** The photos with [ids], in that order, as they change; one that is gone drops out. */
    fun items(ids: List<Long>): Flow<List<MediaItemEntity>> =
        if (ids.isEmpty()) flowOf(emptyList()) else combine(ids.map { mediaDao.observeById(it) }) { found -> found.filterNotNull() }

    fun setRating(id: Long, rating: Int) {
        viewModelScope.launch {
            // What the database has: a second tap may come before the screen shows the first.
            val current = mediaDao.byId(id)?.rating ?: return@launch
            mediaDao.setRating(id, if (rating == current) 0 else rating)
        }
    }

    /** Flags a photo as picked or rejected; the flag it has takes itself away again. [alsoId] is the other file of its raw and JPEG pair. */
    fun setFlag(id: Long, flag: Int, alsoId: Long?) {
        viewModelScope.launch {
            val current = mediaDao.byId(id)?.flag ?: return@launch
            mediaDao.setFlag(listOfNotNull(id, alsoId), if (flag == current) 0 else flag)
        }
    }
}

/**
 * Photos side by side to choose between, zoomed and moved together: pinch one and all follow, so that the same
 * detail of each can be compared. Up to [MOST_COMPARED] can each be picked, rejected and given stars on the spot;
 * more, up to [MOST_SURVEYED], are a survey, picked and rejected and taken out one by one until the few worth
 * comparing are left. A photo taken out is only out of this screen: nothing about it changes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompareScreen(ids: List<Long>, partners: Map<Long, Long>, onClose: () -> Unit, viewModel: CompareViewModel = viewModel()) {
    BackHandler(onBack = onClose)
    val all by remember(ids) { viewModel.items(ids) }.collectAsStateWithLifecycle(emptyList())
    // The photos taken out, as their ids written out with commas: a saved state holds text more surely than lists.
    var takenOut by rememberSaveable(ids) { mutableStateOf("") }
    val out = remember(takenOut) { takenOut.split(',').mapNotNull { it.toLongOrNull() }.toSet() }
    val items = all.filter { it.id !in out }
    val survey = items.size > MOST_COMPARED
    val zoom = rememberZoomState(ids)
    Scaffold(
        contentWindowInsets = SafeInsets,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.compare)) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.close)) } },
            )
        },
    ) { padding ->
        val across = photosAcross(items.size, wide = rememberWindowLayout().sideNavigation)
        val rows = items.chunked(across)
        Column(Modifier.fillMaxSize().padding(padding).background(Color.Black), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEach { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    row.forEach { item ->
                        // Keyed by the grid as well: a picture is loaded at the size of its place, once, and a photo
                        // that gets a larger place when others are taken out is loaded again for it.
                        key(item.id, across, rows.size) {
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            ZoomableBox(resetKey = ids, state = zoom) {
                                if (item.kind == MediaKind.PHOTO && !(item.editsAsSettings && item.edit != null)) {
                                    AsyncImage(
                                        model = rememberMediaModel(item),
                                        contentDescription = item.fileName,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    // A raw file, a photo whose edit is kept as settings, or a video is not shown as
                                    // its file is. A video is its thumbnail. Of a photo the thumbnail is there at once
                                    // where the library has made one, and over it comes the photo drawn for the size
                                    // of its place, as other photos are: they are here to be told apart by their
                                    // detail. A thumbnail not made yet is not waited for: drawing the photo twice
                                    // would only keep the larger one back.
                                    val video = item.kind == MediaKind.VIDEO
                                    val thumbnails = LocalContext.current.appContainer.thumbnails
                                    val made by produceState(video, item.thumbnailPath, item.sizeBytes, item.edit) {
                                        // Not what was true of the photo before its edit or its file changed.
                                        value = video
                                        if (!video) value = withContext(Dispatchers.IO) { thumbnails.fileFor(item.thumbnailPath, item.sizeBytes, item.edit).exists() }
                                    }
                                    // Once the photo is there, the thumbnail under it is let go. It is cut and
                                    // shrunk from another size, and its edge may lie a few pixels beside the photo's.
                                    var fitted by remember(item.path, item.sizeBytes, item.edit) { mutableStateOf(false) }
                                    if (made && !fitted) {
                                        AsyncImage(
                                            model = rememberThumbnailModel(item),
                                            contentDescription = if (video) item.fileName else null,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize().testTag(COMPARE_THUMBNAIL),
                                        )
                                    }
                                    if (!video) {
                                        AsyncImage(
                                            model = rememberFittedModel(item),
                                            contentDescription = item.fileName,
                                            contentScale = ContentScale.Fit,
                                            onSuccess = { fitted = true },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                            // Two are the fewest there is anything to compare between.
                            if (items.size > 2) {
                                Icon(
                                    painterResource(R.drawable.ic_close),
                                    contentDescription = stringResource(R.string.compare_take_out),
                                    tint = Color.White.copy(alpha = 0.8f),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                                        .clickable(role = Role.Button) {
                                            // What is out by now, not when this was drawn: two taps can come within one frame.
                                            val outNow = takenOut.split(',').mapNotNull { it.toLongOrNull() }.toSet()
                                            if (all.count { it.id !in outNow } > 2) takenOut = (outNow + item.id).joinToString(",")
                                        }.padding(7.dp).size(20.dp),
                                )
                            }
                            Verdict(
                                item = item,
                                stars = !survey,
                                onFlag = { viewModel.setFlag(item.id, it, partners[item.id]) },
                                onRate = { viewModel.setRating(item.id, it) },
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                        }
                    }
                    // A row that is not full leaves its place empty rather than stretching the last photo.
                    repeat(across - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Under each photo: its name, whether it is picked or rejected, and its [stars] where there is room for them. */
@Composable
private fun Verdict(item: MediaItemEntity, stars: Boolean, onFlag: (Int) -> Unit, onRate: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
        Text(item.fileName, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.8f), maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painterResource(R.drawable.ic_flag),
                contentDescription = stringResource(R.string.flag_pick),
                tint = if (item.flag == FLAG_PICKED) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.7f),
                modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) { onFlag(FLAG_PICKED) }.padding(7.dp).size(20.dp),
            )
            Icon(
                painterResource(R.drawable.ic_reject),
                contentDescription = stringResource(R.string.flag_reject),
                tint = if (item.flag == FLAG_REJECTED) MaterialTheme.colorScheme.error else Color.White.copy(alpha = 0.7f),
                modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) { onFlag(FLAG_REJECTED) }.padding(7.dp).size(20.dp),
            )
            if (stars) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    for (count in 1..5) {
                        Icon(
                            painterResource(if (count <= item.rating) R.drawable.ic_star_filled else R.drawable.ic_star),
                            contentDescription = pluralStringResource(R.plurals.stars, count, count),
                            tint = if (count <= item.rating) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) { onRate(count) }.padding(3.dp).size(20.dp),
                        )
                    }
                }
            }
        }
    }
}
