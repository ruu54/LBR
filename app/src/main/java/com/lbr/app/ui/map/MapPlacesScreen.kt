package com.lbr.app.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.lbr.app.data.local.db.PlaceEntity
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.ui.theme.LocalLbrPalette
import kotlin.math.roundToInt

@Composable
fun MapPlacesScreen(
    settings: CompanionSettings,
    places: List<PlaceEntity>,
    onUpdateDefaultRadius: (outer: Int, inner: Int) -> Unit,
    onPinPlace: (name: String, lat: Double, lng: Double, isHome: Boolean, isWork: Boolean) -> Unit,
    onDeletePlace: (String) -> Unit
) {
    val palette = LocalLbrPalette.current
    val context = LocalContext.current
    var newPlaceName by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(10.dp)) }

        item {
            Text("Map & Places", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Saved anchors & default ring radii (Google Map canvas lands in M2)",
                color = palette.textMuted,
                fontSize = 12.sp
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = palette.card),
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Default Double-Ring: ${settings.defaultOuterRadiusMeters} m / ${settings.defaultInnerRadiusMeters} m",
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Slider(
                        value = settings.defaultOuterRadiusMeters.toFloat(),
                        onValueChange = { raw ->
                            val outer = ((raw / 50f).roundToInt() * 50).coerceIn(150, 2000)
                            val inner = settings.defaultInnerRadiusMeters.coerceAtMost((outer - 50).coerceAtLeast(100))
                            onUpdateDefaultRadius(outer, inner)
                        },
                        valueRange = 150f..2000f
                    )
                    Slider(
                        value = settings.defaultInnerRadiusMeters.toFloat(),
                        onValueChange = { raw ->
                            val maxInner = (settings.defaultOuterRadiusMeters - 50).coerceAtLeast(100).coerceAtMost(500)
                            val inner = ((raw / 25f).roundToInt() * 25).coerceIn(100, maxInner)
                            onUpdateDefaultRadius(settings.defaultOuterRadiusMeters, inner)
                        },
                        valueRange = 100f..500f
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = palette.card),
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Pin Current Location", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = newPlaceName,
                        onValueChange = { newPlaceName = it },
                        label = { Text("Place name (e.g. Superindo)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                pinHere(context, newPlaceName.ifBlank { "Saved Place" }, false, false, onPinPlace) {
                                    status = it
                                    newPlaceName = ""
                                }
                            },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, palette.accent)
                        ) {
                            Text("Save Pin", fontSize = 12.sp, color = palette.accent)
                        }
                        OutlinedButton(
                            onClick = {
                                pinHere(context, "Home", true, false, onPinPlace) { status = it }
                            },
                            border = BorderStroke(1.dp, palette.healthy)
                        ) {
                            Text("Home", fontSize = 12.sp, color = palette.healthy)
                        }
                        OutlinedButton(
                            onClick = {
                                pinHere(context, "Work", false, true, onPinPlace) { status = it }
                            },
                            border = BorderStroke(1.dp, palette.warning)
                        ) {
                            Text("Work", fontSize = 12.sp, color = palette.warning)
                        }
                    }
                    status?.let { Text(it, color = palette.textMuted, fontSize = 12.sp) }
                }
            }
        }

        item {
            Text("SAVED PLACES (${places.size})", color = palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        if (places.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "No places saved yet. Pin Home, Work, or your favorite store above.",
                        color = palette.textMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(places, key = { it.id }) { place ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val badge = when {
                                place.isHomeAnchor -> " · Home Anchor"
                                place.isWorkAnchor -> " · Work Anchor"
                                else -> ""
                            }
                            Text(
                                "${place.name}$badge",
                                color = palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                "Outer ${place.outerRadiusM} m · Inner ${place.innerRadiusM} m",
                                color = palette.textMuted,
                                fontSize = 12.sp
                            )
                        }
                        IconButton(onClick = { onDeletePlace(place.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete place", tint = palette.textMuted)
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@SuppressLint("MissingPermission")
private fun pinHere(
    context: android.content.Context,
    name: String,
    isHome: Boolean,
    isWork: Boolean,
    onPinPlace: (String, Double, Double, Boolean, Boolean) -> Unit,
    onDone: (String) -> Unit
) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        onDone("Grant Fine Location in Settings → Reminder Health first.")
        return
    }
    LocationServices.getFusedLocationProviderClient(context).lastLocation
        .addOnSuccessListener { loc ->
            if (loc != null) {
                onPinPlace(name, loc.latitude, loc.longitude, isHome, isWork)
                onDone("Pinned '$name' at current location.")
            } else {
                onDone("GPS fix unavailable yet.")
            }
        }
        .addOnFailureListener { onDone("Failed to fetch location.") }
}
