// SPDX-License-Identifier: MPL-2.0
@file:OptIn(ExperimentalFoundationApi::class)

package info.cemu.cemu.games.list

import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import info.cemu.cemu.R
import info.cemu.cemu.common.input.ShoulderButtons
import info.cemu.cemu.common.ui.localization.regionToString
import info.cemu.cemu.common.ui.localization.tr
import info.cemu.cemu.games.GameIcon
import info.cemu.cemu.games.pictures.GamePicture
import info.cemu.cemu.games.pictures.GamePictures
import info.cemu.cemu.nativeinterface.NativeGameTitles.Game
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// ---- Choices, kept between launches ----

enum class GameListMode { GRID, GRID_TITLE_INSIDE, CAROUSEL, LIST }
enum class GameSortMode { ALPHABETICAL, LAST_PLAYED, RECENTLY_ADDED }

data class GameListDisplay(
    val mode: GameListMode = GameListMode.GRID,
    val showTitles: Boolean = true,
    val sort: GameSortMode = GameSortMode.ALPHABETICAL,
    val favoritesFirst: Boolean = true,
    val picture: GamePicture = GamePicture.ICON,
    val backdrop: Boolean = true,
) {
    fun save(context: Context) {
        prefs(context).edit()
            .putString("mode", mode.name)
            .putBoolean("show_titles", showTitles)
            .putString("sort", sort.name)
            .putBoolean("favorites_first", favoritesFirst)
            .putString("picture", picture.name)
            .putBoolean("backdrop", backdrop)
            .apply()
    }

    companion object {
        private fun prefs(context: Context) =
            context.getSharedPreferences("gcc_game_list", Context.MODE_PRIVATE)

        fun load(context: Context): GameListDisplay {
            val p = prefs(context)
            return GameListDisplay(
                mode = runCatching { GameListMode.valueOf(p.getString("mode", null)!!) }.getOrDefault(GameListMode.GRID),
                showTitles = p.getBoolean("show_titles", true),
                sort = runCatching { GameSortMode.valueOf(p.getString("sort", null)!!) }.getOrDefault(GameSortMode.ALPHABETICAL),
                favoritesFirst = p.getBoolean("favorites_first", true),
                picture = if (!GamePictures.isAvailable) GamePicture.ICON
                else runCatching { GamePicture.valueOf(p.getString("picture", null)!!) }.getOrDefault(GamePicture.ICON),
                backdrop = p.getBoolean("backdrop", true),
            )
        }
    }
}

private fun Game.lastPlayedKey(): Int = lastPlayedYear * 10000 + lastPlayedMonth * 100 + lastPlayedDay

/** When the game's file appeared ("recently added"); 0 when it cannot be read. */
private fun Game.addedKey(): Long = try { File(path).lastModified() } catch (_: Exception) { 0L }

fun sortGames(games: List<Game>, display: GameListDisplay): List<Game> {
    val byName = compareBy<Game, String>(String.CASE_INSENSITIVE_ORDER) { it.name ?: "" }
    val order: Comparator<Game> = when (display.sort) {
        GameSortMode.ALPHABETICAL -> byName
        GameSortMode.LAST_PLAYED -> compareByDescending<Game> { it.lastPlayedKey() }.then(byName)
        GameSortMode.RECENTLY_ADDED -> {
            val added = games.associateWith { it.addedKey() }
            compareByDescending<Game> { added[it] ?: 0L }.then(byName)
        }
    }
    val full = if (display.favoritesFirst) compareByDescending<Game> { it.isFavorite }.then(order) else order
    return games.sortedWith(full)
}

// ---- First line: Connect | display, sort, settings ----

@Composable
fun GameListActions(
    display: GameListDisplay,
    onDisplayChanged: (GameListDisplay) -> Unit,
    onConnect: () -> Unit,
    goToSettings: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        VerticalDivider(modifier = Modifier.height(32.dp).padding(horizontal = 8.dp))
        ConnectButton(onConnect)
        VerticalDivider(modifier = Modifier.height(32.dp).padding(horizontal = 8.dp))
        DisplayMenu(display, onDisplayChanged)
        SortMenu(display, onDisplayChanged)
        IconButton(onClick = goToSettings) {
            Icon(painterResource(R.drawable.ic_settings), contentDescription = tr("Settings"))
        }
    }
}

/** Receive the GamePad of another console: the icon, and "Connect" under it. */
@Composable
private fun ConnectButton(onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 0.dp),
    ) {
        GamePadIcon(Modifier.size(width = 44.dp, height = 26.dp))
        Text(tr("Connect"), fontSize = 10.sp, lineHeight = 12.sp)
    }
}

@Composable
private fun DisplayMenu(display: GameListDisplay, onChanged: (GameListDisplay) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.ic_grid_view), contentDescription = tr("Display"))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            fun label(mode: GameListMode) = when (mode) {
                GameListMode.GRID -> tr("Grid")
                GameListMode.GRID_TITLE_INSIDE -> tr("Grid, title on the picture")
                GameListMode.CAROUSEL -> tr("Carousel")
                GameListMode.LIST -> tr("List with details")
            }
            GameListMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(label(mode)) },
                    leadingIcon = { RadioButton(selected = display.mode == mode, onClick = null) },
                    onClick = { onChanged(display.copy(mode = mode)); expanded = false },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(tr("Show game titles")) },
                leadingIcon = { Checkbox(checked = display.showTitles, onCheckedChange = null) },
                onClick = { onChanged(display.copy(showTitles = !display.showTitles)) },
            )
            DropdownMenuItem(
                text = { Text(tr("Blurred picture behind the carousel")) },
                leadingIcon = { Checkbox(checked = display.backdrop, onCheckedChange = null) },
                enabled = display.mode == GameListMode.CAROUSEL,
                onClick = { onChanged(display.copy(backdrop = !display.backdrop)) },
            )
            if (GamePictures.isAvailable) {
                HorizontalDivider()
                fun label(picture: GamePicture) = when (picture) {
                    GamePicture.ICON -> tr("Game icon")
                    GamePicture.BOX -> tr("Box")
                    GamePicture.BOX_3D -> tr("3D box")
                }
                GamePicture.entries.forEach { picture ->
                    DropdownMenuItem(
                        text = { Text(label(picture)) },
                        leadingIcon = { RadioButton(selected = display.picture == picture, onClick = null) },
                        onClick = { onChanged(display.copy(picture = picture)); expanded = false },
                    )
                }
                Text(
                    if (GamePictures.isRefused) tr("ScreenScraper.fr does not answer for now. Try again later.")
                    else tr("Boxes downloaded from ScreenScraper.fr"),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(240.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun SortMenu(display: GameListDisplay, onChanged: (GameListDisplay) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.ic_sort), contentDescription = tr("Sort"))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(tr("Favorites first")) },
                leadingIcon = { Checkbox(checked = display.favoritesFirst, onCheckedChange = null) },
                onClick = { onChanged(display.copy(favoritesFirst = !display.favoritesFirst)) },
            )
            HorizontalDivider()
            fun label(sort: GameSortMode) = when (sort) {
                GameSortMode.ALPHABETICAL -> tr("Alphabetical")
                GameSortMode.LAST_PLAYED -> tr("Last played")
                GameSortMode.RECENTLY_ADDED -> tr("Recently added")
            }
            GameSortMode.entries.forEach { sort ->
                DropdownMenuItem(
                    text = { Text(label(sort)) },
                    leadingIcon = { RadioButton(selected = display.sort == sort, onClick = null) },
                    onClick = { onChanged(display.copy(sort = sort)); expanded = false },
                )
            }
        }
    }
}

/** A Wii U GamePad seen from the front. */
@Composable
fun GamePadIcon(modifier: Modifier = Modifier) {
    val body = MaterialTheme.colorScheme.onSurface
    val screen = MaterialTheme.colorScheme.primary
    val label = tr("Play with the GamePad of another console")
    Canvas(modifier = modifier.semantics { contentDescription = label }) {
        val w = size.width
        val h = size.height
        drawRoundRect(color = body, cornerRadius = CornerRadius(h * 0.35f), style = Stroke(width = 2.dp.toPx()))
        drawRoundRect(
            color = screen,
            topLeft = Offset(w * 0.27f, h * 0.18f),
            size = Size(w * 0.46f, h * 0.64f),
            cornerRadius = CornerRadius(2.dp.toPx()),
        )
        drawCircle(color = body, radius = h * 0.09f, center = Offset(w * 0.14f, h * 0.35f))
        drawCircle(color = body, radius = h * 0.09f, center = Offset(w * 0.86f, h * 0.35f))
        drawCircle(color = body, radius = h * 0.06f, center = Offset(w * 0.14f, h * 0.68f))
        drawCircle(color = body, radius = h * 0.06f, center = Offset(w * 0.86f, h * 0.68f))
    }
}

// ---- The four ways to show the games ----

/** One game: [content] drawn inside the clickable entry (with its long-press menu) given by the screen. */
typealias GameEntry = @Composable (game: Game, modifier: Modifier, content: @Composable () -> Unit) -> Unit

@Composable
fun GameListLayout(games: List<Game>, display: GameListDisplay, entry: GameEntry) {
    when (display.mode) {
        GameListMode.GRID -> GameGrid(games, entry) { GridCard(it, display) }
        GameListMode.GRID_TITLE_INSIDE -> GameGrid(games, entry) { TitleInsideCard(it, display) }
        GameListMode.CAROUSEL -> GameCarousel(games, display, entry)
        GameListMode.LIST -> GameDetailsList(games, display, entry)
    }
}

@Composable
private fun GameGrid(games: List<Game>, entry: GameEntry, card: @Composable (Game) -> Unit) {
    LazyVerticalGrid(
        modifier = Modifier.padding(horizontal = 8.dp).fillMaxSize(),
        columns = GridCells.Adaptive(132.dp),
    ) {
        items(items = games, key = { it.path }) { game ->
            entry(game, Modifier.animateItem()) { card(game) }
        }
    }
}

private const val CARD = 115

/** Height of a Wii U box for its width. */
private const val BOX_RATIO = 1.4f

private fun pictureHeight(width: Int, picture: GamePicture): Int =
    if (picture == GamePicture.ICON) width else (width * BOX_RATIO).toInt()

@Composable
private fun GridCard(game: Game, display: GameListDisplay) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
    ) {
        GameIconWithFavorite(game, CARD, display.picture)
        if (display.showTitles) {
            Text(
                modifier = Modifier.width(CARD.dp).padding(top = 8.dp),
                text = game.name ?: "",
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The title written on the bottom of the picture, on a darker band so it reads well. */
@Composable
private fun TitleInsideCard(game: Game, display: GameListDisplay) {
    Box(modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp).size(CARD.dp, pictureHeight(CARD, display.picture).dp)) {
        GameIconWithFavorite(game, CARD, display.picture)
        if (display.showTitles) {
            Text(
                text = game.name ?: "",
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
                    .background(Brush.verticalGradient(listOf(Color(0x33000000), Color(0xCC000000))))
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}

/** See [CarouselShape]. Only the game in the middle has its name written, whatever the titles option. */
@Composable
private fun GameCarousel(games: List<Game>, display: GameListDisplay, entry: GameEntry) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val middle by remember(state) {
        derivedStateOf {
            val info = state.layoutInfo
            val centre = (info.viewportStartOffset + info.viewportEndOffset) / 2f
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2f - centre) }?.index ?: 0
        }
    }
    // L1 and R1: one game to the left or to the right, then A starts it.
    val inputMode = LocalInputModeManager.current
    val focus = remember { FocusRequester() }
    var goal by remember { mutableStateOf(-1) }
    val last by rememberUpdatedState(games.lastIndex)
    DisposableEffect(state) {
        var move: Job? = null
        val onStep: (Int) -> Unit = { step ->
            // Pressed again while the games still move: counted from where they are going.
            val from = if (move?.isActive == true) goal else middle
            if (last >= 0) {
                goal = (from + step).coerceIn(0, last)
                move?.cancel()
                move = scope.launch {
                    state.animateScrollToItem(goal)
                    inputMode.requestInputMode(InputMode.Keyboard)
                    // Not there any more if the search has just changed the list.
                    runCatching { focus.requestFocus() }
                }
            }
        }
        ShoulderButtons.onStep = onStep
        onDispose { if (ShoulderButtons.onStep === onStep) ShoulderButtons.onStep = null }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (display.backdrop) {
            CarouselBackdrop { games.getOrNull(middle)?.let { GamePictures.get(it, display.picture) ?: it.icon } }
        }
        val nameHeight = 64.dp
        val height = ((maxHeight - nameHeight) * 0.88f).coerceIn(140.dp, 380.dp)
        val width = if (display.picture == GamePicture.ICON) height else height / BOX_RATIO
        val small = (width.value * CarouselShape.SMALL).toInt()
        val side = ((maxWidth - small.dp) / 2).coerceAtLeast(0.dp)
        val gap = 20.dp
        val density = LocalDensity.current
        val step = with(density) { (small.dp + gap).toPx() }
        val bigWidth = with(density) { width.toPx() }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().height(height),
                state = state,
                flingBehavior = rememberSnapFlingBehavior(state),
                contentPadding = PaddingValues(horizontal = side),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(items = games, key = { _, game -> game.path }) { index, game ->
                    val shape = (if (index == goal) Modifier.focusRequester(focus) else Modifier)
                        // With a controller: the chosen game comes to the middle.
                        .onFocusChanged { if (it.isFocused) scope.launch { state.animateScrollToItem(index) } }
                        .graphicsLayer {
                            val info = state.layoutInfo
                            val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return@graphicsLayer
                            val centre = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                            val distance = (item.offset + item.size / 2f - centre) / step
                            val scale = CarouselShape.size(distance) / CarouselShape.SMALL
                            scaleX = scale
                            scaleY = scale
                            translationX = CarouselShape.push(distance) * bigWidth
                        }
                    entry(game, shape) { GameIconWithFavorite(game, small, display.picture) }
                }
            }
            Crossfade(
                targetState = games.getOrNull(middle)?.name ?: "",
                animationSpec = tween(150),
                label = "name",
            ) { name ->
                Text(
                    modifier = Modifier.fillMaxWidth().height(nameHeight).padding(top = 16.dp, start = 24.dp, end = 24.dp),
                    text = name,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Cemu's list, on two columns, with the details of each game. */
@Composable
private fun GameDetailsList(games: List<Game>, display: GameListDisplay, entry: GameEntry) {
    LazyVerticalGrid(
        modifier = Modifier.padding(horizontal = 8.dp).fillMaxSize(),
        columns = GridCells.Fixed(2),
    ) {
        items(items = games, key = { it.path }) { game ->
            entry(game, Modifier.animateItem()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                ) {
                    GameIconWithFavorite(game, 72, display.picture)
                    Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text(
                            game.name ?: "",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val details = MaterialTheme.typography.bodySmall
                        Text(
                            listOf(
                                regionToString(game.region),
                                tr("Version {0}", game.version.toString()),
                                if (game.dlc > 0) tr("DLC {0}", game.dlc.toString()) else null,
                            ).filterNotNull().joinToString(" · "),
                            style = details,
                        )
                        Text(
                            if (game.lastPlayedYear > 0)
                                tr("Last played {0}", "%04d-%02d-%02d".format(game.lastPlayedYear, game.lastPlayedMonth, game.lastPlayedDay)) +
                                    " · " + playTime(game.minutesPlayed)
                            else tr("Never played"),
                            style = details,
                        )
                        Text("%016X".format(game.titleId), style = details, color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
    }
}

private fun playTime(minutes: Int): String =
    if (minutes < 60) tr("{0} min", minutes.toString())
    else tr("{0} h {1} min", (minutes / 60).toString(), (minutes % 60).toString())

@Composable
private fun GameIconWithFavorite(game: Game, sizeDp: Int, picture: GamePicture) {
    val context = LocalContext.current
    LaunchedEffect(game.titleId, picture) { GamePictures.load(context, game, picture) }
    val box = GamePictures.get(game, picture)
    Box(
        modifier = Modifier.size(sizeDp.dp, pictureHeight(sizeDp, picture).dp),
        contentAlignment = Alignment.Center,
    ) {
        if (box != null) {
            Image(bitmap = box, contentDescription = null, modifier = Modifier.fillMaxSize())
        } else {
            GameIcon(game = game, modifier = Modifier.size(sizeDp.dp))
        }
        if (game.isFavorite) {
            Icon(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(24.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                painter = painterResource(R.drawable.ic_favorite),
                tint = MaterialTheme.colorScheme.primary,
                contentDescription = null,
            )
        }
    }
}
