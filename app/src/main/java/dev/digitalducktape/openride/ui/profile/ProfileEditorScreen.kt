package dev.digitalducktape.openride.ui.profile

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.digitalducktape.openride.core.files.OpenRideFileProvider
import dev.digitalducktape.openride.core.profile.AvatarPhotoStore
import dev.digitalducktape.openride.core.ride.HeartRateZone
import dev.digitalducktape.openride.core.ride.HeartRateZoneRange
import dev.digitalducktape.openride.ui.common.ProfileAvatar
import dev.digitalducktape.openride.ui.designsystem.BikePreview
import dev.digitalducktape.openride.ui.designsystem.LocalOrAccent
import dev.digitalducktape.openride.ui.designsystem.OrColors
import dev.digitalducktape.openride.ui.designsystem.OrShapes
import dev.digitalducktape.openride.ui.designsystem.OrSpacing
import dev.digitalducktape.openride.ui.designsystem.OrType
import dev.digitalducktape.openride.ui.designsystem.component.OrEyebrow
import dev.digitalducktape.openride.ui.designsystem.component.OrPrimaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSecondaryButton
import dev.digitalducktape.openride.ui.designsystem.component.OrSwatch
import dev.digitalducktape.openride.ui.designsystem.component.OrTextField
import dev.digitalducktape.openride.ui.designsystem.component.OrTile
import dev.digitalducktape.openride.ui.designsystem.component.OrTopBar
import dev.digitalducktape.openride.ui.designsystem.hrZoneColor
import dev.digitalducktape.openride.ui.designsystem.riderAccent
import dev.digitalducktape.openride.ui.theme.OpenRideTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The profile form connected to its [ProfileEditorViewModel] (the Route half of the Route/Screen
 * split), shared by "Add rider" and "Edit profile" via the view model's two modes. It owns what
 * the stateless [ProfileEditorScreen] can't: the camera and its permission, and saving.
 *
 * The avatar photo comes from the tablet's built-in camera (TakePicture into a FileProvider'd
 * cache file), which [AvatarPhotoStore.importCapture] then center-crops for the circular avatar.
 * The app declares CAMERA for the mini-games head tracker, and Android refuses
 * ACTION_IMAGE_CAPTURE from an app that declares CAMERA without holding it, so the photo button
 * asks for the permission first when needed.
 */
@Composable
fun ProfileEditorRoute(
    viewModel: ProfileEditorViewModel,
    avatarPhotoStore: AvatarPhotoStore,
    title: String,
    onSaved: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var cameraError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (!viewModel.loadForEdit()) onCancel()
    }
    LaunchedEffect(uiState.saved) {
        if (uiState.saved) onSaved()
    }

    // One capture target per screen visit; the camera app writes the raw photo here and
    // importCapture deletes it once the cropped avatar is stored.
    val captureFile = remember {
        File(context.cacheDir, "avatar_capture/capture_${System.currentTimeMillis()}.jpg")
            .also { it.parentFile?.mkdirs() }
    }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (!success) return@rememberLauncherForActivityResult
        scope.launch {
            val storedPath = withContext(Dispatchers.IO) { avatarPhotoStore.importCapture(captureFile) }
            if (storedPath != null) {
                cameraError = null
                viewModel.onPhotoCaptured(storedPath)
            } else {
                cameraError = "Couldn't read the photo from the camera"
            }
        }
    }

    fun launchCamera() {
        try {
            takePicture.launch(OpenRideFileProvider.uriFor(context, captureFile))
        } catch (_: ActivityNotFoundException) {
            cameraError = "No camera app available on this tablet"
        } catch (_: SecurityException) {
            cameraError = "OpenRide needs camera access to take a photo"
        }
    }
    val requestCameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else cameraError = "OpenRide needs camera access to take a photo"
    }

    ProfileEditorScreen(
        uiState = uiState,
        title = title,
        cameraError = cameraError,
        onNameChange = viewModel::onNameChange,
        onWeightChange = viewModel::onWeightChange,
        onFtpChange = viewModel::onFtpChange,
        onBirthYearChange = viewModel::onBirthYearChange,
        onMaxHrChange = viewModel::onMaxHrChange,
        onTakePhoto = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) launchCamera() else requestCameraPermission.launch(Manifest.permission.CAMERA)
        },
        onRemovePhoto = viewModel::onPhotoRemoved,
        onColorSelected = viewModel::onAvatarColorChange,
        onEmojiSelected = viewModel::onAvatarEmojiChange,
        onSave = { scope.launch { viewModel.save() } },
        onCancel = onCancel,
        modifier = modifier,
    )
}

/**
 * The profile form (PRD P0-3), stateless: fits without scrolling on the bike's 1280 × 672 dp
 * window while the keyboard is closed. The avatar (photo, colour, icon) sits in a tile on the
 * left; name, paired weight/FTP, paired birth year/max HR, and the 5-zone HR preview sit in a
 * tile on the right.
 *
 * Save and Cancel live in the top bar, not under the fields: the tablet's on-screen keyboard
 * covers the lower half of the screen, so actions below the inputs would be hidden while typing.
 * On Android 10 fullscreen immersive tablets where IME content insets are omitted, the Rider tile
 * reserves focus-driven bottom clearance and scrolls the active row cleanly above the keyboard.
 *
 * The page previews the rider's own colour: the accent (Save, the focused field) follows the
 * avatar colour being picked, as it will across the app once this rider is active.
 */
@Composable
fun ProfileEditorScreen(
    uiState: ProfileEditorUiState,
    title: String,
    cameraError: String?,
    onNameChange: (String) -> Unit,
    onWeightChange: (String) -> Unit,
    onFtpChange: (String) -> Unit,
    onBirthYearChange: (String) -> Unit,
    onMaxHrChange: (String) -> Unit,
    onTakePhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onColorSelected: (Int) -> Unit,
    onEmojiSelected: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    // -1 = no field focused; 0 = Name, 1 = Weight, 2 = FTP, 3 = Birth year, 4 = Max HR.
    var focusedField by remember { mutableIntStateOf(-1) }
    val focusedRow = when (focusedField) {
        0 -> 0
        1, 2 -> 1
        3, 4 -> 2
        else -> -1
    }
    val imeBottomDp = with(density) { WindowInsets.ime.getBottom(this).toDp() }
    val keyboardClearance = editorKeyboardClearance(imeBottomDp, fieldFocused = focusedRow >= 0)

    // Typing counts too: a rider who drags the page can leave the field under the keyboard, and the
    // next key brings it back.
    val typed = with(uiState) { listOf(name, weightInput, ftpInput, birthYearInput, maxHrInput) }
    LaunchedEffect(focusedRow, scrollState.maxValue, typed) {
        if (focusedRow < 0 || scrollState.maxValue <= 0) return@LaunchedEffect
        val target = if (focusedRow >= 2) scrollState.maxValue else 0
        scrollState.animateScrollTo(target)
    }

    fun Modifier.trackFieldFocus(fieldId: Int): Modifier = onFocusChanged { state ->
        if (state.isFocused) {
            focusedField = fieldId
        } else if (focusedField == fieldId) {
            focusedField = -1
        }
    }

    CompositionLocalProvider(LocalOrAccent provides riderAccent(uiState.avatarColor)) {
        Column(modifier = modifier.fillMaxSize().background(OrColors.Background)) {
            OrTopBar(
                title = title,
                actions = {
                    OrSecondaryButton(text = "Cancel", onClick = onCancel)
                    OrPrimaryButton(text = "Save", onClick = onSave)
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = OrSpacing.ScreenGutter, end = OrSpacing.ScreenGutter, top = OrSpacing.sm, bottom = OrSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
            ) {
                AvatarTile(
                    uiState = uiState,
                    cameraError = cameraError,
                    onTakePhoto = onTakePhoto,
                    onRemovePhoto = onRemovePhoto,
                    onColorSelected = onColorSelected,
                    onEmojiSelected = onEmojiSelected,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                OrTile(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(OrSpacing.lg),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(scrollState),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = OrSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            OrEyebrow(text = "Rider")
                            Text(
                                text = "Only name is required.",
                                style = OrType.Caption,
                                color = OrColors.OnSurfaceMuted,
                                maxLines = 1,
                            )
                        }
                        OrTextField(
                            value = uiState.name,
                            onValueChange = onNameChange,
                            label = "Name",
                            error = uiState.nameError,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier
                                .fillMaxWidth()
                                .trackFieldFocus(0),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = OrSpacing.xs),
                            horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
                        ) {
                            OrTextField(
                                value = uiState.weightInput,
                                onValueChange = onWeightChange,
                                label = "Weight (${uiState.units.weightUnit})",
                                placeholder = ProfileEditorLabels.weightPlaceholder(uiState.units),
                                supportingText = "Improves calorie estimates.",
                                error = uiState.weightError,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                                modifier = Modifier
                                    .weight(1f)
                                    .trackFieldFocus(1),
                            )
                            OrTextField(
                                value = uiState.ftpInput,
                                onValueChange = onFtpChange,
                                label = "FTP (watts)",
                                placeholder = "e.g. 200",
                                supportingText = "Sets your power zones.",
                                error = uiState.ftpError,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                modifier = Modifier
                                    .weight(1f)
                                    .trackFieldFocus(2),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = OrSpacing.xs),
                            horizontalArrangement = Arrangement.spacedBy(OrSpacing.md),
                        ) {
                            OrTextField(
                                value = uiState.birthYearInput,
                                onValueChange = onBirthYearChange,
                                label = "Birth year",
                                placeholder = "e.g. 1985",
                                supportingText = "Only used for max HR.",
                                error = uiState.birthYearError,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                                modifier = Modifier
                                    .weight(1f)
                                    .trackFieldFocus(3),
                            )
                            OrTextField(
                                value = uiState.maxHrInput,
                                onValueChange = onMaxHrChange,
                                label = "Max HR (bpm)",
                                placeholder = ProfileEditorLabels.maxHrPlaceholder(uiState.estimatedMaxHr),
                                supportingText = "Sets heart rate zones.",
                                error = uiState.maxHrError,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = {
                                    focusedField = -1
                                    focusManager.clearFocus()
                                }),
                                modifier = Modifier
                                    .weight(1f)
                                    .trackFieldFocus(4),
                            )
                        }
                        Text(
                            text = ProfileEditorLabels.hrZoneHelper(uiState.estimatedMaxHr, uiState.customMaxHr),
                            style = OrType.Caption,
                            color = OrColors.OnSurfaceMuted,
                            minLines = 2,
                            maxLines = 2,
                            modifier = Modifier.padding(top = OrSpacing.xs),
                        )
                        HrZonePreviewStrip(
                            ranges = uiState.hrZoneRanges,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = OrSpacing.sm),
                        )
                        if (keyboardClearance > 0.dp) {
                            Spacer(Modifier.height(keyboardClearance))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Five equal-width preview tiles (Z1..Z5) showing the rider's exact BPM ranges as they type a
 * birth year or max HR. Always rendered (with muted dashes when unset) so the layout never jumps
 * when the first number is entered.
 *
 * The zone colour sits in a 4 dp top bar; text stays white on [OrColors.SurfaceRaised] to satisfy
 * WCAG AA (>= 4.5 : 1) for every zone.
 */
@Composable
private fun HrZonePreviewStrip(
    ranges: List<HeartRateZoneRange>,
    modifier: Modifier = Modifier,
) {
    val byZone = ranges.associateBy { it.zone }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm),
    ) {
        HeartRateZone.entries.forEach { zone ->
            val range = byZone[zone]
            val rangeText = range?.let(ProfileEditorLabels::zoneRangeText) ?: "–"
            val description = range?.let(ProfileEditorLabels::zoneRangeDescription)
                ?: "Zone ${zone.number}, not set"
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(OrShapes.Small)
                    .background(OrColors.SurfaceRaised)
                    .clearAndSetSemantics { contentDescription = description },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(if (range != null) hrZoneColor(zone) else OrColors.Outline),
                )
                Column(
                    modifier = Modifier.padding(horizontal = OrSpacing.xs, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Z${zone.number}",
                        style = OrType.Badge,
                        color = if (range != null) OrColors.OnBackground else OrColors.OnSurfaceMuted,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = rangeText,
                        style = OrType.Caption.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (range != null) OrColors.OnBackground else OrColors.OnSurfaceMuted,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun AvatarTile(
    uiState: ProfileEditorUiState,
    cameraError: String?,
    onTakePhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onColorSelected: (Int) -> Unit,
    onEmojiSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OrTile(modifier = modifier) {
        OrEyebrow(text = "Avatar")
        Row(
            modifier = Modifier.padding(top = OrSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.lg),
        ) {
            ProfileAvatar(
                photoPath = uiState.avatarPhotoPath,
                color = Color(uiState.avatarColor),
                emoji = uiState.avatarEmoji,
                size = 120.dp,
                emojiSize = 48.sp,
            )
            Column(verticalArrangement = Arrangement.spacedBy(OrSpacing.sm)) {
                OrSecondaryButton(
                    text = ProfileEditorLabels.photoAction(hasPhoto = uiState.avatarPhotoPath != null),
                    onClick = onTakePhoto,
                )
                if (uiState.avatarPhotoPath != null) {
                    OrSecondaryButton(text = "Remove photo", onClick = onRemovePhoto)
                }
            }
        }
        // Always reserves its line, so an error appearing doesn't push the pickers down.
        Text(
            text = cameraError ?: "",
            style = OrType.Caption,
            color = OrColors.Warning,
            modifier = Modifier.padding(top = OrSpacing.sm),
        )

        OrEyebrow(text = "Color", modifier = Modifier.padding(top = OrSpacing.md))
        Row(
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm + OrSpacing.xs),
            modifier = Modifier.padding(top = OrSpacing.sm),
        ) {
            AvatarOptions.colors.forEachIndexed { index, colorInt ->
                OrSwatch(
                    selected = uiState.avatarColor == colorInt,
                    color = Color(colorInt),
                    onClick = { onColorSelected(colorInt) },
                    contentDescription = ProfileEditorLabels.colorDescription(index, AvatarOptions.colors.size),
                )
            }
        }

        OrEyebrow(text = "Icon", modifier = Modifier.padding(top = OrSpacing.lg))
        Row(
            horizontalArrangement = Arrangement.spacedBy(OrSpacing.sm + OrSpacing.xs),
            modifier = Modifier.padding(top = OrSpacing.sm),
        ) {
            AvatarOptions.emojis.forEach { emoji ->
                OrSwatch(
                    selected = uiState.avatarEmoji == emoji,
                    color = OrColors.SurfaceRaised,
                    onClick = { onEmojiSelected(emoji) },
                    contentDescription = ProfileEditorLabels.emojiDescription(emoji),
                ) {
                    Text(text = emoji, fontSize = 22.sp)
                }
            }
        }
    }
}

/** Bottom scroll clearance for the Peloton tablet's ~290 dp soft keyboard on API 29. */
private val PelotonKeyboardClearance = 310.dp

/**
 * How much room the Rider panel leaves under its fields so they can scroll above the keyboard.
 * The app is edge-to-edge, so Android never shrinks the window for the keyboard, adjustResize or
 * not: the panel makes the room itself, from the [imeBottom] inset. Android 10 tablets in
 * immersive mode don't report that inset, so there a focused field reserves a fixed height.
 */
internal fun editorKeyboardClearance(imeBottom: Dp, fieldFocused: Boolean, sdk: Int = Build.VERSION.SDK_INT): Dp = when {
    imeBottom > 0.dp -> imeBottom
    sdk < Build.VERSION_CODES.R && fieldFocused -> PelotonKeyboardClearance
    else -> 0.dp
}

@BikePreview
@Composable
private fun ProfileEditorScreenPreview() {
    OpenRideTheme {
        ProfileEditorScreen(
            uiState = ProfileEditorUiState(
                name = "Sam",
                avatarColor = AvatarOptions.colors[1],
                weightInput = "185",
                ftpInput = "210",
                birthYearInput = "1986",
                currentYear = 2026,
            ),
            title = "Edit profile",
            cameraError = null,
            onNameChange = {},
            onWeightChange = {},
            onFtpChange = {},
            onBirthYearChange = {},
            onMaxHrChange = {},
            onTakePhoto = {},
            onRemovePhoto = {},
            onColorSelected = {},
            onEmojiSelected = {},
            onSave = {},
            onCancel = {},
        )
    }
}
