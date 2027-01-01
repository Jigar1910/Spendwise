package com.jigss.spendwise

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jigss.spendwise.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ---------------- photos, saved privately inside the app ----------------

object PhotoPick {
    // True while the gallery is open, so the app lock does not close the page
    var active = false
}

private fun photoFolder(context: Context): File =
    File(context.filesDir, "photos").apply { mkdirs() }

private fun shrink(bitmap: Bitmap, maxSide: Int): Bitmap {
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= maxSide) return bitmap
    val scale = maxSide.toFloat() / longest
    return Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * scale).toInt().coerceAtLeast(1),
        (bitmap.height * scale).toInt().coerceAtLeast(1),
        true
    )
}

private fun readPhoto(context: Context, uri: Uri, maxSide: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > maxSide) {
                val scale = maxSide.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1)
                )
            }
        }
    }

    // Android 8 and 8.1
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: return null
    val degrees = resolver.openInputStream(uri)?.use {
        when (
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } ?: 0f
    val small = shrink(raw, maxSide)
    if (degrees == 0f) return small
    val turn = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(small, 0, 0, small.width, small.height, turn, true)
}

// Copies the picked photo into the app and returns its file name, or null if it failed
private suspend fun savePhoto(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
    try {
        val bitmap = readPhoto(context, uri, 1600) ?: return@withContext null
        val name = "photo_${System.currentTimeMillis()}.jpg"
        val ok = File(photoFolder(context), name).outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it)
        }
        if (ok) name else null
    } catch (e: Exception) {
        null
    }
}

private suspend fun loadPhoto(context: Context, name: String): ImageBitmap? =
    withContext(Dispatchers.IO) {
        try {
            BitmapFactory.decodeFile(File(photoFolder(context), name).path)?.asImageBitmap()
        } catch (e: Exception) {
            null
        }
    }

// Removes photos that no transaction uses any more. Runs when the app opens.
suspend fun cleanUpPhotos(context: Context, inUse: Set<String>) = withContext(Dispatchers.IO) {
    photoFolder(context).listFiles()?.forEach { if (it.name !in inUse) it.delete() }
    Unit
}

// ---------------- opens and closes the page with an animation ----------------

@Composable
fun TransactionDetailHost(
    tx: ExpenseTransaction?,
    transactions: List<ExpenseTransaction>,
    onEdit: (ExpenseTransaction) -> Unit,
    onDelete: (ExpenseTransaction) -> Unit,
    onPhotoChange: (ExpenseTransaction, String) -> Unit,
    onCashChange: (ExpenseTransaction, Boolean) -> Unit,
    onClose: () -> Unit
) {
    // Keeps the last transaction on screen while the page slides away
    val last = remember { arrayOfNulls<ExpenseTransaction>(1) }
    if (tx != null) last[0] = tx

    // Added only while open, so Back closes this page before the one under it
    if (tx != null) BackHandler(onBack = onClose)

    AnimatedVisibility(
        visible = tx != null,
        enter = slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 3 } +
                fadeIn(tween(260)),
        exit = slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it / 3 } +
                fadeOut(tween(220))
    ) {
        val shown = tx ?: last[0]
        if (shown != null) {
            TransactionDetailPage(
                t = shown,
                transactions = transactions,
                onEdit = { onEdit(shown) },
                onDelete = { onDelete(shown) },
                onPhotoChange = { onPhotoChange(shown, it) },
                onCashChange = { onCashChange(shown, it) },
                onClose = onClose
            )
        }
    }
}

// ---------------- the page ----------------

@Composable
private fun TransactionDetailPage(
    t: ExpenseTransaction,
    transactions: List<ExpenseTransaction>,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onPhotoChange: (String) -> Unit,
    onCashChange: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestPhotoChange by rememberUpdatedState(onPhotoChange)

    val cat = if (t.isIncome) "Income" else categoryFor(t)
    val tint = categoryTint(cat)

    var confirmDelete by remember { mutableStateOf(false) }
    var photoFull by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(t.photo) {
        photo = if (t.photo.isBlank()) null else loadPhoto(context, t.photo)
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        PhotoPick.active = false
        if (uri != null) {
            saving = true
            scope.launch {
                val name = savePhoto(context, uri)
                saving = false
                if (name != null) latestPhotoChange(name)
                else Toast.makeText(context, "Could not add this photo", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val pickPhoto: () -> Unit = {
        PhotoPick.active = true
        picker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .themeBackground()
            .background(tint.copy(alpha = 0.07f))
            .pointerInput(Unit) {}
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            DetailHero(t = t, cat = cat, tint = tint, onClose = onClose)

            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Spacer(modifier = Modifier.height(20.dp))

                Appear(order = 0) {
                    DetailPanel(tint) {
                        DetailLine(
                            Icons.Rounded.Person, tint,
                            if (t.isIncome) "From" else "Paid to", t.title
                        )
                        DetailLine(Icons.Rounded.Category, tint, "Category", cat)
                        DetailLine(
                            Icons.Rounded.Schedule, tint,
                            "Date and time", t.time.ifBlank { "Not saved" }
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        PaidWithPicker(cash = t.cash) { if (it != t.cash) onCashChange(it) }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Appear(order = 1) {
                    PhotoCard(
                        photo = photo,
                        hasPhoto = t.photo.isNotBlank(),
                        saving = saving,
                        tint = tint,
                        onPick = pickPhoto,
                        onOpen = { photoFull = true },
                        onRemove = { onPhotoChange("") }
                    )
                }

                val same = transactions.filter {
                    it.isIncome == t.isIncome &&
                            it.title.trim().equals(t.title.trim(), ignoreCase = true)
                }
                if (same.size >= 2) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Appear(order = 2) {
                        DetailPanel(tint) {
                            Text(
                                if (t.isIncome) "You received money from ${t.title} ${same.size} times"
                                else "You paid ${t.title} ${same.size} times",
                                color = TextWhite,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                "${rupees(same.sumOf { amountToDouble(it.amount) })} in total",
                                color = TextWhiteSoft,
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                if (t.note.isNotBlank()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Appear(order = 3) {
                        DetailPanel(tint) {
                            Text("Note", color = TextWhiteSoft, fontSize = 12.sp)
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(t.note, color = TextWhite, fontSize = 15.sp, lineHeight = 21.sp)
                        }
                    }
                }

                if (t.message.isNotBlank() && t.message != "Added manually in the app.") {
                    Spacer(modifier = Modifier.height(14.dp))
                    Appear(order = 4) {
                        DetailPanel(tint) {
                            Text("Bank message", color = TextWhiteSoft, fontSize = 12.sp)
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                if (PrivacyState.hidden) "Hidden for privacy. Show amounts to read it."
                                else t.message,
                                color = TextWhite,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }

        // ---- Buttons, always visible ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = { confirmDelete = true },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, ExpenseRed),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ExpenseRed)
            ) {
                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Delete", fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = onEdit,
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = lerp(tint, Color.Black, 0.40f),
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Edit", fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (confirmDelete) {
        DeleteDialog(
            onKeep = { confirmDelete = false },
            onDelete = {
                confirmDelete = false
                onDelete()
            }
        )
    }

    val fullPhoto = photo
    if (photoFull && fullPhoto != null) {
        Dialog(
            onDismissRequest = { photoFull = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { photoFull = false },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = fullPhoto,
                    contentDescription = "Photo of ${t.title}, tap to close",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}

// ---------------- colourful top ----------------

@Composable
private fun DetailHero(t: ExpenseTransaction, cat: String, tint: Color, onClose: () -> Unit) {
    val dark = lerp(tint, Color.Black, 0.58f)
    val bright = lerp(tint, Color.Black, 0.36f)

    // Slow floating circles
    val drift = rememberInfiniteTransition(label = "drift")
    val move by drift.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(5200, easing = LinearEasing), RepeatMode.Reverse),
        label = "move"
    )

    // Icon pops in, then the amount counts up
    val pop = remember { Animatable(0.3f) }
    val count = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch {
            pop.animateTo(
                1f,
                spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
        count.animateTo(1f, tween(750, delayMillis = 120, easing = FastOutSlowInEasing))
    }

    val shape = RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(dark, bright)))
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 50.dp, y = (-30).dp)
                .size(190.dp)
                .graphicsLayer {
                    translationY = move * 26.dp.toPx()
                    translationX = -move * 14.dp.toPx()
                }
                .background(Color.White.copy(alpha = 0.10f), CircleShape)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-46).dp, y = 40.dp)
                .size(150.dp)
                .graphicsLayer {
                    translationY = -move * 22.dp.toPx()
                    translationX = move * 18.dp.toPx()
                }
                .background(Color.White.copy(alpha = 0.08f), CircleShape)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    if (t.isIncome) "Money received" else "Payment",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                EyeToggle()
            }

            Spacer(modifier = Modifier.height(20.dp))

            Box(
                modifier = Modifier
                    .size(88.dp)
                    .graphicsLayer {
                        scaleX = pop.value
                        scaleY = pop.value
                    }
                    .background(Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                CategoryIcon(cat, 42)
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                t.title,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(4.dp))

            val amountText =
                if (count.value >= 1f) t.amount
                else rupeesRaw(amountToDouble(t.amount) * count.value)
            Text(
                maskIf((if (t.isIncome) "+" else "−") + amountText),
                color = Color.White,
                fontSize = 44.sp,
                lineHeight = 52.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.18f))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    cat,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

// ---------------- photo ----------------

@Composable
private fun PhotoCard(
    photo: ImageBitmap?,
    hasPhoto: Boolean,
    saving: Boolean,
    tint: Color,
    onPick: () -> Unit,
    onOpen: () -> Unit,
    onRemove: () -> Unit
) {
    if (photo != null && hasPhoto) {
        DetailPanel(tint) {
            Image(
                bitmap = photo,
                contentDescription = "Transaction photo, tap to see it full screen",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onOpen() },
                contentScale = ContentScale.Crop
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onRemove) { Text("Remove", color = ExpenseRed) }
                TextButton(onClick = onPick, enabled = !saving) {
                    Text(if (saving) "Adding…" else "Change photo", color = TextWhite)
                }
            }
        }
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(tint.copy(alpha = 0.26f), tint.copy(alpha = 0.10f))
                )
            )
            .border(1.dp, tint.copy(alpha = 0.40f), RoundedCornerShape(24.dp))
            .clickable(enabled = !saving) { onPick() }
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .background(lerp(tint, Color.Black, 0.36f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (saving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    Icons.Rounded.AddAPhoto,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                if (saving) "Adding photo…" else "Add a photo",
                color = TextWhite,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "A bill, the thing you bought, or a memory",
                color = TextWhiteSoft,
                fontSize = 13.sp
            )
        }
    }
}

// ---------------- small pieces ----------------

// Cards come in one after another
@Composable
private fun Appear(order: Int, content: @Composable () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(160L + order * 80L)
        progress.animateTo(1f, tween(380, easing = FastOutSlowInEasing))
    }
    Box(
        modifier = Modifier.graphicsLayer {
            alpha = progress.value
            translationY = (1f - progress.value) * 36.dp.toPx()
        }
    ) {
        content()
    }
}

@Composable
private fun DetailPanel(tint: Color, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PanelColor)
            .border(1.dp, tint.copy(alpha = 0.28f), shape)
            .padding(18.dp),
        content = content
    )
}

@Composable
private fun DetailLine(icon: ImageVector, tint: Color, label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .background(tint.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = TextWhiteSoft, fontSize = 12.sp)
            Text(value, color = TextWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun DeleteDialog(onKeep: () -> Unit, onDelete: () -> Unit) {
    Dialog(onDismissRequest = onKeep) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(PanelColor)
                .border(1.dp, GlassBorder, RoundedCornerShape(28.dp))
                .padding(24.dp)
        ) {
            Text(
                "Delete this transaction?",
                color = TextWhite,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Your totals will be updated. You can undo for a few seconds.",
                color = TextWhiteSoft,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            Spacer(modifier = Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onKeep,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Keep it", color = TextWhite)
                }
                Button(
                    onClick = onDelete,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ExpenseRed,
                        contentColor = Color.White
                    )
                ) {
                    Text("Delete", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}