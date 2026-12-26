package com.lbr.app.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.lbr.app.data.local.db.PlaceEntity
import com.lbr.app.data.local.db.PlaceTagEntity
import com.lbr.app.data.remote.GeocodeResult
import com.lbr.app.data.repository.PlaceWithTags
import com.lbr.app.domain.model.CompanionSettings
import com.lbr.app.ui.theme.LocalLbrPalette
import kotlinx.coroutines.launch
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint as OsmGeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MapPlacesScreen(
    settings: CompanionSettings,
    placesWithTags: List<PlaceWithTags>,
    allTags: List<PlaceTagEntity>,
    onSearchPlaces: suspend (String) -> Result<List<GeocodeResult>>,
    onUpdateDefaultRadius: (outer: Int, inner: Int) -> Unit,
    onSavePlaceWithTags: (PlaceEntity, List<String>) -> Unit,
    onDeletePlace: (String) -> Unit,
    onCreateTag: (String) -> Unit,
    onDeleteTag: (String) -> Unit
) {
    val palette = LocalLbrPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<GeocodeResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    // Draft pin editor state
    var editingPlaceId by remember { mutableStateOf<String?>(null) }
    var pinName by remember { mutableStateOf("") }
    var pinAddress by remember { mutableStateOf("") }
    var pinLat by remember { mutableStateOf<Double?>(null) }
    var pinLng by remember { mutableStateOf<Double?>(null) }
    var pinOuter by remember { mutableIntStateOf(settings.defaultOuterRadiusMeters) }
    var pinInner by remember { mutableIntStateOf(settings.defaultInnerRadiusMeters) }
    var pinIsHome by remember { mutableStateOf(false) }
    var pinIsWork by remember { mutableStateOf(false) }
    var pinIsMuted by remember { mutableStateOf(false) }
    val pinTagIds = remember { mutableStateListOf<String>() }
    var newTagDraft by remember { mutableStateOf("") }

    // Default center: first saved place or Yogyakarta (-7.7956, 110.3695)
    val defaultCenter = remember(placesWithTags.size) {
        placesWithTags.firstOrNull()?.place?.let { OsmGeoPoint(it.lat, it.lng) }
            ?: OsmGeoPoint(-7.7956, 110.3695)
    }
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }

    fun openDraftAt(name: String, address: String, lat: Double, lng: Double) {
        editingPlaceId = null
        pinName = name
        pinAddress = address
        pinLat = lat
        pinLng = lng
        pinOuter = settings.defaultOuterRadiusMeters
        pinInner = settings.defaultInnerRadiusMeters
        pinIsHome = false
        pinIsWork = false
        pinIsMuted = false
        pinTagIds.clear()
        mapViewRef?.controller?.animateTo(OsmGeoPoint(lat, lng), 15.5, 400L)
    }

    fun editExisting(pwt: PlaceWithTags) {
        editingPlaceId = pwt.place.id
        pinName = pwt.place.name
        pinAddress = pwt.place.address
        pinLat = pwt.place.lat
        pinLng = pwt.place.lng
        pinOuter = pwt.place.outerRadiusM
        pinInner = pwt.place.innerRadiusM
        pinIsHome = pwt.place.isHomeAnchor
        pinIsWork = pwt.place.isWorkAnchor
        pinIsMuted = pwt.place.isMuted
        pinTagIds.clear()
        pinTagIds.addAll(pwt.tags.map { it.id })
        mapViewRef?.controller?.animateTo(OsmGeoPoint(pwt.place.lat, pwt.place.lng), 15.5, 400L)
    }

    DisposableEffect(Unit) {
        onDispose {
            mapViewRef?.onDetach()
            mapViewRef = null
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(8.dp)) }

        item {
            Text("Map & Places", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Tap the map or search to pin places with Double-Ring radii",
                color = palette.textMuted,
                fontSize = 12.sp
            )
        }

        // Search bar (Nominatim, no API key needed)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search place (e.g. Superindo)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    if (searchQuery.isNotBlank()) {
                        searching = true
                        scope.launch {
                            onSearchPlaces(searchQuery)
                                .onSuccess {
                                    searchResults = it
                                    if (it.isEmpty()) status = "No places found for '$searchQuery'"
                                }
                                .onFailure { status = "Search failed: ${it.message}" }
                            searching = false
                        }
                    }
                }) {
                    Icon(Icons.Filled.Search, contentDescription = "Search", tint = palette.accent)
                }
                IconButton(onClick = {
                    fetchCurrentLocation(context) { lat, lng, err ->
                        if (lat != null && lng != null) {
                            openDraftAt("My Location", "", lat, lng)
                            status = "Centered on current GPS fix"
                        } else {
                            status = err
                        }
                    }
                }) {
                    Icon(Icons.Filled.MyLocation, contentDescription = "My location", tint = palette.accent)
                }
            }
            if (searching) {
                Text("Searching OpenStreetMap...", color = palette.textMuted, fontSize = 12.sp)
            }
        }

        if (searchResults.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        searchResults.forEach { res ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        openDraftAt(res.shortName, res.displayName, res.lat, res.lng)
                                        searchResults = emptyList()
                                    }
                                    .padding(8.dp)
                            ) {
                                Text(res.shortName, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(res.displayName, color = palette.textMuted, fontSize = 11.sp, maxLines = 2)
                            }
                        }
                    }
                }
            }
        }

        // Interactive osmdroid map
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(270.dp)
                    .clip(RoundedCornerShape(18.dp))
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        MapView(ctx).apply {
                            setTileSource(TileSourceFactory.MAPNIK)
                            setMultiTouchControls(true)
                            controller.setZoom(14.0)
                            controller.setCenter(defaultCenter)
                            mapViewRef = this
                        }
                    },
                    update = { map ->
                        map.overlays.clear()
                        // Tap-to-pin handler
                        val eventsOverlay = MapEventsOverlay(object : MapEventsReceiver {
                            override fun singleTapConfirmedHelper(p: OsmGeoPoint): Boolean {
                                openDraftAt(
                                    name = pinName.ifBlank { "Pinned Place" },
                                    address = "",
                                    lat = p.latitude,
                                    lng = p.longitude
                                )
                                return true
                            }

                            override fun longPressHelper(p: OsmGeoPoint): Boolean = false
                        })
                        map.overlays.add(eventsOverlay)

                        // Draw saved places + outer/inner rings
                        placesWithTags.forEach { pwt ->
                            val center = OsmGeoPoint(pwt.place.lat, pwt.place.lng)
                            val outerPoly = Polygon(map).apply {
                                points = Polygon.pointsAsCircle(center, pwt.place.outerRadiusM.toDouble())
                                fillPaint.color = AndroidColor.argb(36, 139, 92, 246)
                                outlinePaint.color = AndroidColor.argb(180, 139, 92, 246)
                                outlinePaint.strokeWidth = 3f
                            }
                            map.overlays.add(outerPoly)

                            if (settings.doubleRingEnabled) {
                                val innerPoly = Polygon(map).apply {
                                    points = Polygon.pointsAsCircle(center, pwt.place.innerRadiusM.toDouble())
                                    fillPaint.color = AndroidColor.argb(46, 34, 197, 94)
                                    outlinePaint.color = AndroidColor.argb(180, 34, 197, 94)
                                    outlinePaint.strokeWidth = 2.5f
                                }
                                map.overlays.add(innerPoly)
                            }

                            val marker = Marker(map).apply {
                                position = center
                                title = pwt.place.name
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                setOnMarkerClickListener { _, _ ->
                                    editExisting(pwt)
                                    true
                                }
                            }
                            map.overlays.add(marker)
                        }

                        // Draw draft pin preview
                        val dLat = pinLat
                        val dLng = pinLng
                        if (dLat != null && dLng != null) {
                            val center = OsmGeoPoint(dLat, dLng)
                            val draftOuter = Polygon(map).apply {
                                points = Polygon.pointsAsCircle(center, pinOuter.toDouble())
                                fillPaint.color = AndroidColor.argb(48, 245, 158, 11)
                                outlinePaint.color = AndroidColor.argb(220, 245, 158, 11)
                                outlinePaint.strokeWidth = 3.5f
                            }
                            map.overlays.add(draftOuter)
                            if (settings.doubleRingEnabled) {
                                val draftInner = Polygon(map).apply {
                                    points = Polygon.pointsAsCircle(center, pinInner.toDouble())
                                    fillPaint.color = AndroidColor.argb(56, 236, 72, 153)
                                    outlinePaint.color = AndroidColor.argb(220, 236, 72, 153)
                                    outlinePaint.strokeWidth = 3f
                                }
                                map.overlays.add(draftInner)
                            }
                            val draftMarker = Marker(map).apply {
                                position = center
                                title = pinName.ifBlank { "New Pin" }
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                            }
                            map.overlays.add(draftMarker)
                        }
                        map.invalidate()
                    }
                )
            }
            status?.let {
                Text(it, color = palette.textMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }

        // Pin / Place Editor card when active
        if (pinLat != null && pinLng != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (editingPlaceId == null) "New Place Pin" else "Edit Place",
                                color = palette.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            val existingId = editingPlaceId
                            if (existingId != null) {
                                Button(
                                    onClick = {
                                        val deletedName = pinName.trim().ifBlank { "pin" }
                                        onDeletePlace(existingId)
                                        pinLat = null
                                        pinLng = null
                                        editingPlaceId = null
                                        status = "Deleted '$deletedName'"
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFDC2626),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "Delete Pin",
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Delete Pin", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                IconButton(onClick = { pinLat = null; pinLng = null; editingPlaceId = null }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = palette.textMuted)
                                }
                            }
                        }

                        OutlinedTextField(
                            value = pinName,
                            onValueChange = { pinName = it },
                            label = { Text("Place name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("Outer Ring: $pinOuter m · Inner Ring: $pinInner m", color = palette.textMuted, fontSize = 12.sp)
                        Slider(
                            value = pinOuter.toFloat(),
                            onValueChange = { raw ->
                                pinOuter = ((raw / 50f).roundToInt() * 50).coerceIn(150, 2000)
                                pinInner = pinInner.coerceAtMost((pinOuter - 50).coerceAtLeast(100))
                            },
                            valueRange = 150f..2000f
                        )
                        Slider(
                            value = pinInner.toFloat(),
                            onValueChange = { raw ->
                                val maxInner = (pinOuter - 50).coerceAtLeast(100).coerceAtMost(500)
                                pinInner = ((raw / 25f).roundToInt() * 25).coerceIn(100, maxInner)
                            },
                            valueRange = 100f..500f
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = pinIsHome,
                                onClick = { pinIsHome = !pinIsHome; if (pinIsHome) pinIsWork = false },
                                label = { Text("Home Anchor", fontSize = 12.sp) }
                            )
                            FilterChip(
                                selected = pinIsWork,
                                onClick = { pinIsWork = !pinIsWork; if (pinIsWork) pinIsHome = false },
                                label = { Text("Work Anchor", fontSize = 12.sp) }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Mute reminders at this place", color = palette.textPrimary, fontSize = 12.sp)
                            Switch(checked = pinIsMuted, onCheckedChange = { pinIsMuted = it })
                        }

                        if (allTags.isNotEmpty()) {
                            Text("Tags", color = palette.textMuted, fontSize = 11.sp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                allTags.forEach { tag ->
                                    val sel = tag.id in pinTagIds
                                    FilterChip(
                                        selected = sel,
                                        onClick = {
                                            if (sel) pinTagIds.remove(tag.id) else pinTagIds.add(tag.id)
                                        },
                                        label = { Text("#${tag.name}", fontSize = 11.sp) }
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    pinLat = null
                                    pinLng = null
                                    editingPlaceId = null
                                },
                                modifier = Modifier.weight(0.36f),
                                border = BorderStroke(1.dp, palette.border)
                            ) {
                                Text("Cancel", color = palette.textPrimary)
                            }
                            Button(
                                onClick = {
                                    val id = editingPlaceId ?: when {
                                        pinIsHome -> "anchor_home"
                                        pinIsWork -> "anchor_work"
                                        else -> UUID.randomUUID().toString()
                                    }
                                    val entity = PlaceEntity(
                                        id = id,
                                        name = pinName.trim().ifBlank { "Saved Place" },
                                        lat = pinLat!!,
                                        lng = pinLng!!,
                                        address = pinAddress,
                                        isHomeAnchor = pinIsHome,
                                        isWorkAnchor = pinIsWork,
                                        outerRadiusM = pinOuter,
                                        innerRadiusM = pinInner,
                                        isMuted = pinIsMuted
                                    )
                                    onSavePlaceWithTags(entity, pinTagIds.toList())
                                    status = "Saved '${entity.name}'"
                                    pinLat = null
                                    pinLng = null
                                    editingPlaceId = null
                                },
                                modifier = Modifier.weight(0.64f),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                            ) {
                                Text("Save Place")
                            }
                        }
                    }
                }
            }
        }

        // Default Radius card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = palette.card),
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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

        // Reusable Place #Tags
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = palette.card),
                border = BorderStroke(1.dp, palette.border),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("REUSABLE PLACE #TAGS", color = palette.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newTagDraft,
                            onValueChange = { newTagDraft = it },
                            label = { Text("e.g. Groceries, Pharmacy") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = {
                            if (newTagDraft.isNotBlank()) {
                                onCreateTag(newTagDraft)
                                newTagDraft = ""
                            }
                        }) { Text("+ Tag", fontSize = 12.sp) }
                    }
                    if (allTags.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            allTags.forEach { tag ->
                                FilterChip(
                                    selected = false,
                                    onClick = { onDeleteTag(tag.id) },
                                    label = { Text("#${tag.name} ×", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("SAVED PLACES (${placesWithTags.size})", color = palette.textMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }

        if (placesWithTags.isEmpty()) {
            item {
                Text(
                    "No places saved yet. Search or tap the map above to pin Home, Work, or your favorite store.",
                    color = palette.textMuted,
                    fontSize = 12.sp
                )
            }
        } else {
            items(placesWithTags, key = { it.place.id }) { pwt ->
                val place = pwt.place
                Card(
                    colors = CardDefaults.cardColors(containerColor = palette.card),
                    border = BorderStroke(1.dp, palette.border),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editExisting(pwt) }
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
                                place.isHomeAnchor -> " · Home"
                                place.isWorkAnchor -> " · Work"
                                place.isMuted -> " · Muted"
                                else -> ""
                            }
                            Text("${place.name}$badge", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            val tagStr = pwt.tags.joinToString(" ") { "#${it.name}" }
                            Text(
                                "Outer ${place.outerRadiusM} m · Inner ${place.innerRadiusM} m${if (tagStr.isNotBlank()) " · $tagStr" else ""}",
                                color = palette.textMuted,
                                fontSize = 12.sp
                            )
                        }
                        IconButton(onClick = {
                            if (editingPlaceId == place.id) {
                                pinLat = null
                                pinLng = null
                                editingPlaceId = null
                            }
                            onDeletePlace(place.id)
                            status = "Deleted '${place.name}'"
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete place", tint = palette.textMuted)
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@SuppressLint("MissingPermission")
private fun fetchCurrentLocation(
    context: android.content.Context,
    callback: (lat: Double?, lng: Double?, error: String?) -> Unit
) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        callback(null, null, "Grant Fine Location in Settings → Reminder Health first.")
        return
    }
    LocationServices.getFusedLocationProviderClient(context).lastLocation
        .addOnSuccessListener { loc ->
            if (loc != null) callback(loc.latitude, loc.longitude, null)
            else callback(null, null, "GPS fix unavailable yet.")
        }
        .addOnFailureListener { callback(null, null, "Failed to fetch location.") }
}
