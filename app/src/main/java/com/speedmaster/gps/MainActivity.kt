package com.speedmaster.gps

import android.Manifest
import android.content.Context
import android.content.Intent
import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.IBinder
import android.content.pm.PackageManager
import android.location.Location
import android.os.Bundle
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.DisposableEffect
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.MapTileIndex
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.events.MapEventsReceiver
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import java.util.concurrent.ConcurrentLinkedQueue

private val Black = Color(0xFF000000)
private val Panel = Color(0xFF050707)
private val Green = Color(0xFF00E5A0)
private val Gold = Color(0xFFD8B15A)
private val Muted = Color(0xFF8B9A98)
data class StopPoint(val latitude:Double,val longitude:Double,val durationSeconds:Long)
data class Trip(val date:String,val mode:String,val distance:Double,val avg:Double,val max:Double,val seconds:Long,val route:List<Pair<Double,Double>>?=null,val stops:List<StopPoint> = emptyList())

class MainActivity : ComponentActivity() {
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        permissionResultGranted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        permissionResultReady = true
    }
    override fun onCreate(savedInstanceState:Bundle?) { super.onCreate(savedInstanceState); setContent { SpeedApp(this,::startGps,::stopGps,::askLocation) } }
    private fun askLocation() { permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)) }
    private fun startGps() {
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) { askLocation(); return }
        ContextCompat.startForegroundService(this,Intent(this,GpsTrackingService::class.java).setAction(GpsTrackingService.ACTION_START))
    }
    private fun stopGps(){ startService(Intent(this,GpsTrackingService::class.java).setAction(GpsTrackingService.ACTION_STOP)) }
    override fun onDestroy(){ super.onDestroy() }
}
@Volatile private var latestLocation:Location?=null
private val pendingLocations = ConcurrentLinkedQueue<Location>()
@Volatile private var permissionResultGranted=false
@Volatile private var permissionResultReady=false

@Composable fun SpeedApp(ctx:Context,start:()->Unit,stop:()->Unit,ask:()->Unit) {
    var tab by remember { mutableStateOf("Medidor") }
    var mode by remember { mutableStateOf("Carro") }
    var unit by remember { mutableStateOf("km/h") }
    var running by remember { mutableStateOf(false) }
    var hud by remember { mutableStateOf(false) }
    var speed by remember { mutableDoubleStateOf(0.0) }
    var maxSpeed by remember { mutableDoubleStateOf(0.0) }
    var distance by remember { mutableDoubleStateOf(0.0) }
    var seconds by remember { mutableLongStateOf(0L) }
    var alert by remember { mutableIntStateOf(130) }
    var alertEnabled by remember { mutableStateOf(true) }
    var trips by remember { mutableStateOf(loadTrips(ctx)) }
    var deleteTripIndex by remember { mutableStateOf<Int?>(null) }
    var selectedTrip by remember { mutableStateOf<Trip?>(null) }
    var clockStyle by remember { mutableStateOf(ctx.getSharedPreferences("speedmaster",0).getString("clockStyle","Sport") ?: "Sport") }
    var lightTheme by remember { mutableStateOf(ctx.getSharedPreferences("speedmaster",0).getBoolean("lightTheme",false)) }
    var satelliteMap by remember { mutableStateOf(ctx.getSharedPreferences("speedmaster",0).getBoolean("satelliteMap",false)) }
    var currentPosition by remember { mutableStateOf<Pair<Double,Double>?>(null) }
    var currentBearing by remember { mutableFloatStateOf(0f) }
    var destination by remember { mutableStateOf<Pair<Double,Double>?>(null) }
    var points by remember { mutableStateOf(listOf<Pair<Double,Double>>()) }
    var lastTime by remember { mutableLongStateOf(0L) }
    var lastLoc by remember { mutableStateOf<Location?>(null) }
    var recentFixes by remember { mutableStateOf(listOf<Location>()) }
    var stops by remember { mutableStateOf(listOf<StopPoint>()) }
    var stoppedSeconds by remember { mutableLongStateOf(0L) }
    var activeStopIndex by remember { mutableIntStateOf(-1) }
    var waitingForPermissionStart by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while(true) {
            if(permissionResultReady) {
                permissionResultReady=false
                if(waitingForPermissionStart && permissionResultGranted) {
                    seconds=0L; distance=0.0; maxSpeed=0.0; speed=0.0
                    points=emptyList(); stops=emptyList(); stoppedSeconds=0L; activeStopIndex=-1
                    lastLoc=null; lastTime=0L; recentFixes=emptyList(); latestLocation=null; pendingLocations.clear()
                    running=true
                    start()
                }
                waitingForPermissionStart=false
            }
            kotlinx.coroutines.delay(250)
        }
    }
    LaunchedEffect(tab) { while(tab=="Mapa") {
        latestLocation?.let { l ->
            if(l.hasAccuracy() && l.accuracy<60) {
                currentPosition=Pair(l.latitude,l.longitude)
                if(l.hasBearing()) currentBearing=l.bearing
            }
        }
        kotlinx.coroutines.delay(1000)
    } }
    LaunchedEffect(running) {
        while(running) {
            kotlinx.coroutines.delay(1000)
            // Drain every GPS fix in timestamp order. Do not collapse several fixes into lastLocation.
            val batch=mutableListOf<Location>()
            while(true) { val fix=pendingLocations.poll() ?: break; batch.add(fix) }
            for(l in batch.sortedBy { it.time }) {
                if(!l.hasAccuracy() || l.accuracy>35f || l.time<=lastTime) continue
                val now=System.currentTimeMillis()
                if(now-l.time>10000L) continue
                val elapsed=if(lastTime>0L) (l.time-lastTime).toDouble()/1000.0 else 0.0
                val previous=lastLoc
                val delta=if(previous!=null && elapsed in 0.25..5.0) previous.distanceTo(l).toDouble() else 0.0
                val segmentKmh=if(elapsed>0.0) delta/elapsed*3.6 else 0.0
                val rawKmh=if(l.hasSpeed() && l.speed.isFinite() && l.speed>=0f) l.speed.toDouble()*3.6 else Double.NaN
                val speedAcc=if(Build.VERSION.SDK_INT>=26 && l.hasSpeedAccuracy()) l.speedAccuracyMetersPerSecond.toDouble()*3.6 else Double.POSITIVE_INFINITY
                val modeLimit=when(mode) { "Caminar" -> 12.0; "Bicicleta" -> 85.0; else -> 260.0 }
                val segmentPlausible=delta>=minMovement && elapsed in 0.25..5.0 && segmentKmh<=modeLimit && l.accuracy<=25f
                val gpsPlausible=rawKmh.isFinite() && rawKmh<=modeLimit && (speedAcc<=9.0 || speedAcc==Double.POSITIVE_INFINITY && l.accuracy<=12f)
                // Prefer the fused GPS speed when its reported uncertainty is good; otherwise use
                // the distance/time estimate from consecutive fixes, never a 7-second rolling window.
                var measured=when {
                    gpsPlausible && speedAcc<=5.4 -> rawKmh
                    segmentPlausible -> segmentKmh
                    gpsPlausible -> rawKmh
                    else -> Double.NaN
                }
                val minMovement=when(mode) { "Caminar" -> 0.12; "Bicicleta" -> 0.25; else -> 0.35 }
                val likelyStopped=previous!=null && elapsed in 0.25..5.0 &&
                    delta < minMovement && (!rawKmh.isFinite() || rawKmh<1.2 || speedAcc>7.0)
                if(likelyStopped) measured=0.0
                if(measured.isFinite() && measured in 0.0..modeLimit) {
                    // Reject isolated spikes using a mode-aware acceleration envelope.
                    val accelerationLimit=when(mode) { "Caminar" -> 13.0; "Bicicleta" -> 28.0; else -> 55.0 }
                    val allowedRise=if(elapsed>0.0) accelerationLimit*elapsed.coerceAtMost(2.0) else modeLimit
                    val candidate=if(speed>0.8 && measured>speed+allowedRise) Double.NaN else measured
                    if(candidate.isFinite()) {
                        val nextSpeed=when {
                            candidate==0.0 -> 0.0
                            speed<=0.8 -> candidate.coerceAtMost(if(mode=="Caminar") 9.0 else if(mode=="Bicicleta") 35.0 else 80.0)
                            else -> speed*0.35+candidate*0.65
                        }
                        speed=if(nextSpeed<1.0) 0.0 else nextSpeed
                        if(speed>0.0) maxSpeed=max(maxSpeed,speed)
                        if(speed==0.0) {
                            stoppedSeconds+=(if(elapsed>0.0) elapsed.toLong().coerceAtLeast(1L) else 1L)
                            if(stoppedSeconds>=10L) {
                                if(activeStopIndex<0) { stops=stops+StopPoint(l.latitude,l.longitude,stoppedSeconds); activeStopIndex=stops.lastIndex }
                                else if(activeStopIndex in stops.indices) stops=stops.toMutableList().also { it[activeStopIndex]=it[activeStopIndex].copy(durationSeconds=stoppedSeconds) }
                            }
                        } else { stoppedSeconds=0L; activeStopIndex=-1 }
                        val maxSegment=when(mode) { "Caminar" -> 35.0; "Bicicleta" -> 100.0; else -> 180.0 }
                        if(previous!=null && elapsed in 0.25..5.0 && delta>=minMovement && delta<=maxSegment && segmentKmh<=modeLimit && l.accuracy<=25f) {
                            distance+=delta/1000.0
                            points=(points+Pair(l.latitude,l.longitude)).takeLast(5000)
                        } else if(points.isEmpty()) points=listOf(Pair(l.latitude,l.longitude))
                        lastLoc=Location(l)
                        lastTime=l.time
                        currentPosition=Pair(l.latitude,l.longitude)
                        if(l.hasBearing()) currentBearing=l.bearing
                        if(alertEnabled && speed>=alert) (ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.vibrate(VibrationEffect.createOneShot(180,VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        // A rejected spike must not poison the next distance/time calculation.
                        lastLoc=Location(l); lastTime=l.time
                    }
                } else {
                    lastLoc=Location(l); lastTime=l.time
                }
            }
            val newest=latestLocation
            if(newest!=null && System.currentTimeMillis()-newest.time>3500L) speed=0.0
            seconds++
        }
    }
    val display=if(unit=="km/h") speed else speed*0.621371
    val mainMax=if(unit=="km/h") maxSpeed else maxSpeed*0.621371
    val avgKmh=if(seconds>0) distance*3600.0/seconds else 0.0
    val mainAvg=if(unit=="km/h") avgKmh else avgKmh*0.621371
    val dialMaxKmh=when(mode) { "Bicicleta" -> 100.0; "Caminar" -> 35.0; else -> 220.0 }
    val dialMax=if(unit=="km/h") dialMaxKmh else dialMaxKmh*0.621371
    val dialSpeed=display.coerceIn(0.0,dialMax)
    val colorStops=listOf(Color(0xFF00D98B),Color(0xFFFF4FA3),Color(0xFF9B59E8),Color(0xFF55D9F2),Color(0xFF2563EB),Color(0xFFFF8A24),Color(0xFFFF3030))
    val edge=colorStops[((dialSpeed/dialMax*7.0).toInt()).coerceIn(0,6)]
    val pageBg=if(lightTheme) Color(0xFFF0F3F2) else Color(0xFF000000)
    val pageText=if(lightTheme) Color(0xFF10191A) else Color.White
    MaterialTheme(colorScheme=darkColorScheme(primary=Green,background=Black,surface=Panel)) {
        Column(Modifier.fillMaxSize().background(pageBg).padding(horizontal=15.dp)) {
            Row(Modifier.fillMaxWidth().padding(top=12.dp,bottom=10.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).background(Color(0xFF000000),CircleShape).border(1.dp,Gold,CircleShape),contentAlignment=Alignment.Center){ Icon(Icons.Filled.Speed,null,tint=Gold,modifier=Modifier.size(23.dp)) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)){
                    Text("SPEEDMASTER",color=pageText,fontWeight=FontWeight.Black,letterSpacing=2.8.sp,fontSize=20.sp)
                    Text("GPS  •  PERFORMANCE",color=Gold,fontSize=9.sp,letterSpacing=2.1.sp,fontWeight=FontWeight.Bold)
                }
                Column(horizontalAlignment=Alignment.End){
                    Icon(Icons.Filled.GpsFixed,null,tint=if(running) edge else Green,modifier=Modifier.size(23.dp))
                    Text(if(running) "GPS ACTIVO" else "GPS LISTO",color=Muted,fontSize=8.sp,letterSpacing=1.sp)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when(tab) {
                    "Medidor" -> PremiumDashboard(mode, { mode=it }, running, dialSpeed, unit, mainMax.coerceAtMost(dialMax), mainAvg, distance, seconds, edge, hud, {hud=!hud}, clockStyle, lightTheme) {
                        if(!running){
                            if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(ctx,Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) { waitingForPermissionStart=true; ask() }
                            else { seconds=0L; distance=0.0; maxSpeed=0.0; speed=0.0; points=emptyList(); stops=emptyList(); stoppedSeconds=0L; activeStopIndex=-1; lastLoc=null; lastTime=0L; recentFixes=emptyList(); latestLocation=null; running=true; start() }
                        } else {
                            running=false; stop(); speed=0.0
                            if(seconds>0L){
                                val sdf=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault())
                                val completedTrip=Trip(sdf.format(Date()),mode,distance,avgKmh,maxSpeed,seconds,points.toList(),stops.toList())
                                trips=trips+completedTrip
                                saveTrips(ctx,trips)
                            }
                        }
                    }
                    "Mapa" -> Column(Modifier.fillMaxSize().padding(bottom=8.dp)){
                        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                            Column { Text("MAPA EN DIRECTO",color=Gold,fontWeight=FontWeight.Bold,fontSize=12.sp,letterSpacing=1.7.sp); Text(if(currentPosition==null) "Activa ubicación para centrar el mapa" else "Toca el mapa para marcar destino",color=Muted,fontSize=10.sp,fontWeight=FontWeight.Bold) }
                            Button(onClick={
                                if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(ctx,Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) ask() else start()
                            },contentPadding=PaddingValues(horizontal=10.dp,vertical=5.dp)){
                                Icon(Icons.Filled.MyLocation,null,tint=Color.White,modifier=Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text("MI UBICACIÓN",fontSize=9.sp,fontWeight=FontWeight.Bold)
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            listOf(false,true).forEach { satellite ->
                                val selected=satelliteMap==satellite
                                OutlinedButton(onClick={ satelliteMap=satellite; ctx.getSharedPreferences("speedmaster",0).edit().putBoolean("satelliteMap",satellite).apply() },modifier=Modifier.weight(1f),contentPadding=PaddingValues(vertical=8.dp),border=androidx.compose.foundation.BorderStroke(1.dp,if(selected) Green else Color(0xFF35534B)),colors=ButtonDefaults.outlinedButtonColors(containerColor=if(selected) Color(0xFF103B2B) else Color(0xFF080E0D))) {
                                    Icon(if(satellite) Icons.Filled.SatelliteAlt else Icons.Filled.Map,null,tint=if(selected) Green else Muted,modifier=Modifier.size(16.dp)); Spacer(Modifier.width(5.dp)); Text(if(satellite) "SATÉLITE" else "MAPA",color=if(selected) Green else Color.White,fontSize=10.sp,fontWeight=FontWeight.Bold)
                                }
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth().shadow(13.dp,RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).border(1.5.dp,Color(0xFF355F50),RoundedCornerShape(22.dp)).background(Panel,RoundedCornerShape(22.dp)).padding(3.dp)){ LiveRouteMap(points,currentPosition,currentBearing,destination,{destination=it},Modifier.fillMaxSize().clip(RoundedCornerShape(19.dp)),stops,satelliteMap) }
                        Row(Modifier.fillMaxWidth().padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            MetricCard("DISTANCIA","%.2f".format(distance),"km",Icons.Filled.Route,Gold,Modifier.weight(1f))
                            MetricCard("MÁXIMA","%.1f".format(maxSpeed),"km/h",Icons.Filled.TrendingUp,edge,Modifier.weight(1f))
                        }
                    }
                    "Recorridos" -> {
                        val detail=selectedTrip
                        if(detail!=null){
                            Column(Modifier.fillMaxSize().padding(top=6.dp,bottom=6.dp)){
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                    IconButton(onClick={selectedTrip=null}){Icon(Icons.Filled.ArrowBack,null,tint=Green)}
                                    Column(Modifier.weight(1f)){Text("DETALLES DEL VIAJE",color=Gold,fontWeight=FontWeight.Black,fontSize=14.sp);Text(detail.date,color=Muted,fontSize=11.sp)}
                                }
                                Row(Modifier.fillMaxWidth().padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    listOf(false,true).forEach { satellite ->
                                        val selected=satelliteMap==satellite
                                        OutlinedButton(onClick={ satelliteMap=satellite; ctx.getSharedPreferences("speedmaster",0).edit().putBoolean("satelliteMap",satellite).apply() },modifier=Modifier.weight(1f),contentPadding=PaddingValues(vertical=7.dp),border=androidx.compose.foundation.BorderStroke(1.dp,if(selected) Green else Color(0xFF35534B)),colors=ButtonDefaults.outlinedButtonColors(containerColor=if(selected) Color(0xFF103B2B) else Color(0xFF080E0D))) {
                                            Icon(if(satellite) Icons.Filled.SatelliteAlt else Icons.Filled.Map,null,tint=if(selected) Green else Muted,modifier=Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(if(satellite) "SATÉLITE" else "MAPA",color=if(selected) Green else Color.White,fontSize=9.sp,fontWeight=FontWeight.Bold)
                                        }
                                    }
                                }
                                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(20.dp)).border(1.dp,Color(0xFF24413B),RoundedCornerShape(20.dp))){
                                    LiveRouteMap(detail.route?:emptyList(),detail.route?.lastOrNull(),0f,null,{},Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)),detail.stops,satelliteMap)
                                }
                                Text(if(detail.route.isNullOrEmpty()) "Sin trayectoria GPS guardada" else "TRAYECTORIA DEL RECORRIDO",color=Gold,fontWeight=FontWeight.Bold,fontSize=11.sp,modifier=Modifier.padding(top=8.dp,bottom=6.dp))
                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    MetricCard("DISTANCIA","%.2f".format(detail.distance),"km",Icons.Filled.Route,Green,Modifier.weight(1f))
                                    MetricCard("MÁXIMA","%.1f".format(detail.max),"km/h",Icons.Filled.TrendingUp,Gold,Modifier.weight(1f))
                                }
                                Row(Modifier.fillMaxWidth().padding(top=7.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    MetricCard("MEDIA","%.1f".format(detail.avg),"km/h",Icons.Filled.ShowChart,Color(0xFF56D8FF),Modifier.weight(1f))
                                    MetricCard("DURACIÓN","%02d:%02d:%02d".format(detail.seconds/3600,(detail.seconds/60)%60,detail.seconds%60),"",Icons.Filled.Timer,Gold,Modifier.weight(1f))
                                }
                                Text("Modo: ${detail.mode}",color=Muted,fontWeight=FontWeight.Bold,fontSize=12.sp,modifier=Modifier.padding(top=7.dp))
                            }
                        } else Column(Modifier.fillMaxSize().padding(top=12.dp)){
                            Text("TUS RECORRIDOS",color=Gold,fontWeight=FontWeight.Black,fontSize=14.sp,letterSpacing=1.8.sp)
                            Text("Toca un viaje para ver su mapa y estadísticas",color=Color(0xFFB7C4C1),fontSize=11.sp,fontWeight=FontWeight.Medium)
                            if(deleteTripIndex!=null) AlertDialog(onDismissRequest={deleteTripIndex=null},title={Text("Borrar recorrido",fontWeight=FontWeight.Bold)},text={Text("¿Quieres borrar solamente este recorrido?")},confirmButton={TextButton(onClick={deleteTripIndex?.let { idx -> if(idx in trips.indices) trips=trips.toMutableList().also{it.removeAt(idx)} };saveTrips(ctx,trips);deleteTripIndex=null}){Text("BORRAR",color=Color(0xFFFF6575),fontWeight=FontWeight.Bold)}},dismissButton={TextButton(onClick={deleteTripIndex=null}){Text("CANCELAR")}})
                            Spacer(Modifier.height(12.dp))
                            if(trips.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Column(horizontalAlignment=Alignment.CenterHorizontally){Icon(Icons.Filled.Route,null,tint=Muted,modifier=Modifier.size(38.dp));Spacer(Modifier.height(10.dp));Text("Todavía no hay recorridos",color=Color.White,fontWeight=FontWeight.SemiBold);Text("Tus viajes aparecerán aquí al finalizarlos.",color=Muted,fontSize=11.sp)}}
                            else LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)){items(trips.indices.reversed().toList()){idx->
                                val t=trips[idx]
                                Row(Modifier.fillMaxWidth().shadow(9.dp,RoundedCornerShape(17.dp)).background(Color(0xFF080E0D),RoundedCornerShape(17.dp)).border(1.dp,Color(0xFF29443A),RoundedCornerShape(17.dp)).clickable{selectedTrip=t}.padding(15.dp),verticalAlignment=Alignment.CenterVertically){
                                    Box(Modifier.size(40.dp).background(Color(0xFF132720),CircleShape),contentAlignment=Alignment.Center){Icon(Icons.Filled.Route,null,tint=Green)}
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)){Text(t.mode.uppercase(),color=Color.White,fontWeight=FontWeight.Bold,fontSize=13.sp);Text(t.date,color=Muted,fontSize=10.sp);Text("Media %.1f km/h  ·  Máxima %.1f km/h".format(t.avg,t.max),color=Muted,fontSize=10.sp)}
                                    Column(horizontalAlignment=Alignment.End){Text("%.2f".format(t.distance),color=Green,fontWeight=FontWeight.Bold,fontSize=18.sp);Text("km",color=Muted,fontSize=10.sp);IconButton(onClick={deleteTripIndex=idx},modifier=Modifier.size(32.dp)){Icon(Icons.Filled.Delete,null,tint=Color(0xFFFF6575),modifier=Modifier.size(17.dp))}}
                                    Icon(Icons.Filled.ChevronRight,null,tint=Muted)
                                }
                            }}
                        }
                    }
                    else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=12.dp,bottom=20.dp)){
                        Text("AJUSTES",color=Gold,fontWeight=FontWeight.Bold,fontSize=13.sp,letterSpacing=1.8.sp)
                        Text("Configura tu experiencia de conducción",color=Muted,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
                        Spacer(Modifier.height(14.dp))
                        Column(Modifier.fillMaxWidth().shadow(12.dp,RoundedCornerShape(18.dp)).background(Color(0xFF0B1214),RoundedCornerShape(18.dp)).border(1.dp,Color(0xFF35534B),RoundedCornerShape(18.dp)).padding(16.dp)){
                            Text("TEMA DE PANTALLA",color=Muted,fontSize=12.sp,letterSpacing=1.4.sp,fontWeight=FontWeight.Black)
                        Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            listOf(false,true).forEach { light -> Box(Modifier.weight(1f).background(if(lightTheme==light) Color(0xFF082319) else Color(0xFF050707),RoundedCornerShape(12.dp)).border(1.dp,if(lightTheme==light) Green else Color(0xFF151D1B),RoundedCornerShape(12.dp)).clickable{lightTheme=light;ctx.getSharedPreferences("speedmaster",0).edit().putBoolean("lightTheme",light).apply()}.padding(12.dp),contentAlignment=Alignment.Center){ Text(if(light) "CLARO" else "OSCURO AMOLED",color=if(lightTheme==light) Green else Color.White,fontWeight=FontWeight.Bold,fontSize=10.sp) } }
                        }
                        HorizontalDivider(color=Color(0xFF263234),modifier=Modifier.padding(vertical=12.dp))
                        Text("DISEÑO DEL RELOJ",color=Muted,fontSize=12.sp,letterSpacing=1.4.sp,fontWeight=FontWeight.Black)
                        Row(Modifier.fillMaxWidth().padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                            listOf("Sport","Digital","Minimal").forEach { style ->
                                Column(Modifier.weight(1f).background(if(clockStyle==style) Color(0xFF123328) else Color(0xFF11191B),RoundedCornerShape(12.dp)).border(1.dp,if(clockStyle==style) Green else Color(0xFF263234),RoundedCornerShape(12.dp)).clickable{clockStyle=style;ctx.getSharedPreferences("speedmaster",0).edit().putString("clockStyle",style).apply()}.padding(7.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                    ClockPreview(style,if(clockStyle==style) Green else Muted)
                                    Spacer(Modifier.height(5.dp))
                                    Text(style,color=if(clockStyle==style) Green else Color.White,fontWeight=FontWeight.Bold,fontSize=10.sp)
                                    Text(if(style=="Sport") "Aguja + halo" else if(style=="Digital") "Velocidad digital" else "Limpio",color=Muted,fontSize=7.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("UNIDAD DE VELOCIDAD",color=Muted,fontSize=12.sp,letterSpacing=1.4.sp,fontWeight=FontWeight.Black)
                            Spacer(Modifier.height(9.dp))
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                listOf("km/h","mph").forEach { u -> Box(Modifier.weight(1f).background(if(unit==u) Color(0xFF123328) else Color(0xFF11191B),RoundedCornerShape(12.dp)).border(1.dp,if(unit==u) Green else Color(0xFF263234),RoundedCornerShape(12.dp)).clickable{unit=u}.padding(14.dp),contentAlignment=Alignment.Center){ Text(u,color=if(unit==u) Green else Color.White,fontWeight=FontWeight.Bold) } }
                            }
                            HorizontalDivider(color=Color(0xFF263234),modifier=Modifier.padding(vertical=17.dp))
                            Text("ALERTA DE VELOCIDAD",color=Muted,fontSize=11.sp,letterSpacing=1.4.sp,fontWeight=FontWeight.Bold)
                            Row(verticalAlignment=Alignment.CenterVertically){ Slider(value=alert.toFloat(),onValueChange={alert=it.toInt()},valueRange=40f..180f,modifier=Modifier.weight(1f)); Text("$alert km/h",color=Gold,fontWeight=FontWeight.Bold,fontSize=12.sp) }
                            Row(verticalAlignment=Alignment.CenterVertically){ Text("Vibración de alerta",color=Color.White,modifier=Modifier.weight(1f)); Switch(checked=alertEnabled,onCheckedChange={alertEnabled=it}) }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("COLORES DINÁMICOS",color=Muted,fontSize=11.sp,letterSpacing=1.4.sp,fontWeight=FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth().background(Color(0xFF0B1214),RoundedCornerShape(15.dp)).padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                            listOf(Green,Color(0xFFB56BFF),Color(0xFF56D8FF),Color(0xFF347BFF),Color(0xFFFF963C),Color(0xFFFF3C4F)).forEach{ Box(Modifier.size(25.dp).background(it,CircleShape)) }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Los colores cambian según la velocidad en km/h, aunque la unidad de pantalla esté configurada en mph.",color=Muted,fontSize=12.sp,fontWeight=FontWeight.Medium)
                        Spacer(Modifier.height(12.dp))
                        Text("SPEEDMASTER GPS  •  AMOLED EDITION",color=Gold,fontSize=10.sp,letterSpacing=1.2.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top=8.dp,bottom=7.dp).shadow(14.dp,RoundedCornerShape(23.dp)).background(Color(0xFF050707),RoundedCornerShape(23.dp)).border(1.dp,Color(0xFF30483F),RoundedCornerShape(23.dp)).padding(horizontal=5.dp,vertical=6.dp),horizontalArrangement=Arrangement.SpaceEvenly){
                listOf(Triple("Medidor",Icons.Filled.Speed,"SPEED"),Triple("Mapa",Icons.Filled.Map,"MAPA"),Triple("Recorridos",Icons.Filled.Route,"VIAJES"),Triple("Ajustes",Icons.Filled.Tune,"AJUSTES")).forEach{ item ->
                    Column(Modifier.weight(1f).shadow(if(tab==item.first) 8.dp else 0.dp,RoundedCornerShape(13.dp)).background(if(tab==item.first) Color(0xFF103B2B) else Color.Transparent,RoundedCornerShape(13.dp)).border(if(tab==item.first) 1.dp else 0.dp,if(tab==item.first) Green.copy(alpha=.75f) else Color.Transparent,RoundedCornerShape(13.dp)).clickable{tab=item.first}.padding(vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally){
                        Icon(item.second,null,tint=if(tab==item.first) Green else Muted,modifier=Modifier.size(19.dp))
                        Spacer(Modifier.height(3.dp))
                        Text(item.third,color=if(tab==item.first) Green else Muted,fontSize=10.sp,fontWeight=FontWeight.Black,letterSpacing=.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun PremiumDashboard(
    mode:String,onMode:(String)->Unit,running:Boolean,speed:Double,unit:String,
    maxSpeed:Double,average:Double,distance:Double,seconds:Long,edge:Color,
    hud:Boolean,onHud:()->Unit,clockStyle:String,lightTheme:Boolean,onStart:()->Unit
){
    val glow by androidx.compose.animation.animateColorAsState(edge,animationSpec=tween(220),label="dynamicGaugeColor")
    val textMain=if(lightTheme) Color(0xFF10191A) else Color(0xFFF4F6F7)
    val panel=if(lightTheme) Color(0xFFE5E9E9) else Color(0xFF0B1012)
    val muted=if(lightTheme) Color(0xFF536168) else Color(0xFF8B9A98)
    Column(
        Modifier.fillMaxSize().background(if(lightTheme) Color(0xFFF0F3F2) else Color.Black).padding(horizontal=12.dp, vertical=4.dp),
        horizontalAlignment=Alignment.CenterHorizontally
    ){
        Row(Modifier.fillMaxWidth().padding(top=3.dp,bottom=7.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text("VELOCÍMETRO",color=textMain,fontSize=19.sp,fontWeight=FontWeight.Black,letterSpacing=1.4.sp)
                Text(if(running) "MEDICIÓN EN TIEMPO REAL" else "LISTO PARA SALIR",color=muted,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=.8.sp)
            }
            Icon(Icons.Filled.Speed,null,tint=Gold,modifier=Modifier.size(25.dp))
        }
        Row(Modifier.fillMaxWidth().padding(bottom=7.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf("Carro","Bicicleta","Caminar").forEach { m ->
                val selected=mode==m
                val icon=when(m){"Carro"->Icons.Filled.DirectionsCar;"Bicicleta"->Icons.Filled.PedalBike;else->Icons.Filled.DirectionsWalk}
                Column(
                    Modifier.weight(1f).height(48.dp).shadow(if(selected) 7.dp else 2.dp,RoundedCornerShape(13.dp))
                        .background(if(selected) Color(0xFF18352F) else Color(0xFF101416),RoundedCornerShape(13.dp))
                        .border(1.dp,if(selected) Gold else Color(0xFF394247),RoundedCornerShape(13.dp))
                        .clickable{onMode(m)},horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center
                ){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
                        Icon(icon,null,tint=if(selected) Gold else Color(0xFFB8C1C4),modifier=Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(when(m){"Carro"->"AUTO";"Bicicleta"->"BIKE";else->"PIE"},color=if(selected) Gold else Color(0xFFB8C1C4),fontSize=11.sp,fontWeight=FontWeight.Black,letterSpacing=.5.sp)
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical=2.dp),contentAlignment=Alignment.Center){
            SpeedGauge(
                speed,unit,glow,mode,clockStyle,lightTheme,
                latestLocation?.takeIf { it.hasAltitude() }?.altitude,
                Modifier.fillMaxSize()
            )
        }
        Row(Modifier.fillMaxWidth().padding(top=5.dp,bottom=6.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)){
            StatPillar("MEDIA","%.1f".format(average),unit,Icons.Filled.ShowChart,Color(0xFF56D8FF),Modifier.weight(1f))
            StatPillar("MÁXIMA","%.0f".format(maxSpeed),unit,Icons.Filled.TrendingUp,Gold,Modifier.weight(1f))
            StatPillar("DISTANCIA","%.2f".format(distance),"km",Icons.Filled.Route,Color(0xFFB7C1C4),Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top=2.dp,bottom=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
            Column(
                Modifier.weight(1f).heightIn(min=66.dp).shadow(9.dp,RoundedCornerShape(15.dp))
                    .background(panel,RoundedCornerShape(15.dp))
                    .border(1.dp,if(lightTheme) Color(0xFFB9C3C5) else Color(0xFF394247),RoundedCornerShape(15.dp))
                    .padding(horizontal=12.dp,vertical=9.dp),
                verticalArrangement=Arrangement.Center
            ){
                Text("TIEMPO DE VIAJE",color=muted,fontSize=9.sp,letterSpacing=1.sp,fontWeight=FontWeight.Black)
                Text("%02d:%02d:%02d".format(seconds/3600,(seconds/60)%60,seconds%60),color=textMain,fontSize=21.sp,fontWeight=FontWeight.Black)
            }
            OutlinedButton(onClick=onHud,shape=RoundedCornerShape(13.dp),contentPadding=PaddingValues(horizontal=10.dp,vertical=12.dp),border=androidx.compose.foundation.BorderStroke(1.dp,if(hud) Color(0xFF6AAEFF) else Color(0xFF354A56))){
                Icon(Icons.Filled.Navigation,null,tint=Color(0xFF78B6FF),modifier=Modifier.size(15.dp))
                Spacer(Modifier.width(3.dp))
                Text(if(hud) "HUD" else "HUD",color=Color(0xFF8DBBFF),fontSize=9.sp,fontWeight=FontWeight.Bold)
            }
            Button(onClick=onStart,shape=RoundedCornerShape(14.dp),contentPadding=PaddingValues(horizontal=12.dp,vertical=13.dp),colors=ButtonDefaults.buttonColors(containerColor=if(running) Color(0xFF9F2940) else Color(0xFF087A55))){
                Icon(if(running) Icons.Filled.Stop else Icons.Filled.PlayArrow,null,tint=Color.White,modifier=Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(if(running) "FINALIZAR" else "INICIAR",color=Color.White,fontSize=10.sp,fontWeight=FontWeight.Black,letterSpacing=.3.sp)
            }
        }
    }
}

@Composable
fun StatPillar(label:String,value:String,unit:String,icon:androidx.compose.ui.graphics.vector.ImageVector,accent:Color,modifier:Modifier=Modifier){
    Column(modifier.shadow(9.dp,RoundedCornerShape(15.dp)).background(Color(0xFF101416),RoundedCornerShape(15.dp)).border(1.dp,Color(0xFF394247),RoundedCornerShape(15.dp)).padding(horizontal=10.dp,vertical=11.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){ Icon(icon,null,tint=accent,modifier=Modifier.size(12.dp)); Spacer(Modifier.width(4.dp)); Text(label,color=Muted,fontSize=11.sp,fontWeight=FontWeight.Black,letterSpacing=.6.sp) }
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment=Alignment.Bottom){ Text(value,color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Black,maxLines=1); Spacer(Modifier.width(3.dp)); Text(unit,color=accent,fontSize=11.sp,fontWeight=FontWeight.Black) }
    }
}

@Composable fun Metric(label:String,value:String){ Column(horizontalAlignment=Alignment.CenterHorizontally){ Text(value,color=Color.White,fontSize=16.sp,fontWeight=FontWeight.Bold); Text(label,color=Muted,fontSize=8.sp,letterSpacing=1.sp) } }
@Composable fun RouteCanvas(points:List<Pair<Double,Double>>,modifier:Modifier=Modifier){ Canvas(modifier){ drawLine(Color(0xFF263936),Offset(size.width*.08f,size.height*.5f),Offset(size.width*.92f,size.height*.5f),strokeWidth=1f); drawLine(Color(0xFF263936),Offset(size.width*.5f,size.height*.08f),Offset(size.width*.5f,size.height*.92f),strokeWidth=1f); if(points.size>1){ val xs=points.map{it.first.toFloat()}; val ys=points.map{it.second.toFloat()}; val minX=xs.minOrNull()!!; val maxX=xs.maxOrNull()!!; val minY=ys.minOrNull()!!; val maxY=ys.maxOrNull()!!; val dx=(maxX-minX).coerceAtLeast(.0001f); val dy=(maxY-minY).coerceAtLeast(.0001f); val p=Path(); points.forEachIndexed{i,v-> val x=size.width*.12f+(v.first.toFloat()-minX)/dx*size.width*.76f; val y=size.height*.12f+(v.second.toFloat()-minY)/dy*size.height*.76f; if(i==0)p.moveTo(x,y) else p.lineTo(x,y) }; drawPath(p,Green,style=Stroke(width=4f,cap=StrokeCap.Round)); val v=points.last(); drawCircle(Gold,7f,Offset(size.width*.12f+(v.first.toFloat()-minX)/dx*size.width*.76f,size.height*.12f+(v.second.toFloat()-minY)/dy*size.height*.76f)) } else { drawCircle(Green,4f,Offset(size.width/2,size.height/2)) } } }
private fun loadTrips(c:Context):List<Trip> = try { Gson().fromJson(c.getSharedPreferences("speedmaster",0).getString("trips","[]"),object:TypeToken<List<Trip>>(){}.type) ?: emptyList() } catch(_:Exception){ emptyList() }
private fun saveTrips(c:Context,t:List<Trip>){ c.getSharedPreferences("speedmaster",0).edit().putString("trips",Gson().toJson(t)).apply() }


@Composable
fun MetricCard(label:String,value:String,unit:String,icon:androidx.compose.ui.graphics.vector.ImageVector,accent:Color,modifier:Modifier=Modifier){
    Column(modifier.shadow(10.dp,RoundedCornerShape(15.dp)).background(Color(0xFF101416),RoundedCornerShape(15.dp)).border(1.dp,Color(0xFF394247),RoundedCornerShape(15.dp)).padding(horizontal=11.dp,vertical=13.dp),horizontalAlignment=Alignment.Start){
        Row(verticalAlignment=Alignment.CenterVertically){
            Icon(icon,null,tint=accent,modifier=Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
            Text(label,color=Muted,fontSize=9.sp,letterSpacing=.7.sp,fontWeight=FontWeight.Black)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment=Alignment.Bottom){
            Text(value,color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Bold,maxLines=1)
            Spacer(Modifier.width(3.dp))
            Text(unit,color=accent,fontSize=9.sp,fontWeight=FontWeight.SemiBold)
        }
    }
}

@Composable
fun ClockPreview(style:String,accent:Color){
    Canvas(Modifier.fillMaxWidth().height(47.dp)){
        val c=Offset(size.width/2,size.height/2)
        val r=minOf(size.width*.36f,size.height*.43f)
        val start=135f
        val sweep=270f
        drawArc(accent.copy(alpha=.22f),start,sweep,false,Offset(c.x-r,c.y-r),androidx.compose.ui.geometry.Size(r*2,r*2),style=Stroke(3f))
        drawArc(accent,start,if(style=="Minimal") sweep*.62f else sweep,false,Offset(c.x-r,c.y-r),androidx.compose.ui.geometry.Size(r*2,r*2),style=Stroke(if(style=="Clásico") 3.5f else 2.5f,cap=StrokeCap.Round))
        val count=if(style=="Sport") 24 else 6
        repeat(count+1){i->
            val a=Math.toRadians((start+i*sweep/count).toDouble())
            val p1=Offset(c.x+kotlin.math.cos(a).toFloat()*(r-3f),c.y+kotlin.math.sin(a).toFloat()*(r-3f))
            val p2=Offset(c.x+kotlin.math.cos(a).toFloat()*(r-if(style=="Sport") 9f else 6f),c.y+kotlin.math.sin(a).toFloat()*(r-if(style=="Clásico") 9f else 6f))
            drawLine(accent,p1,p2,if(style=="Sport") 1.8f else 1.2f)
        }
        if(style!="Minimal" && style!="Digital"){
            val tip=Offset(c.x-r*.56f,c.y+r*.56f)
            drawLine(accent,c,tip,2.2f,cap=StrokeCap.Round)
            drawCircle(accent,2.4f,c)
        } else drawCircle(accent,3f,c)
    }
}

@Composable
fun CasioDigits(value:Int,color:Color,modifier:Modifier=Modifier){
    val digits=value.coerceAtLeast(0).toString().takeLast(3).padStart(3,'0')
    val masks=mapOf(
        '0' to intArrayOf(1,1,1,1,1,1,0), '1' to intArrayOf(0,1,1,0,0,0,0),
        '2' to intArrayOf(1,1,0,1,1,0,1), '3' to intArrayOf(1,1,1,1,0,0,1),
        '4' to intArrayOf(0,1,1,0,0,1,1), '5' to intArrayOf(1,0,1,1,0,1,1),
        '6' to intArrayOf(1,0,1,1,1,1,1), '7' to intArrayOf(1,1,1,0,0,0,0),
        '8' to intArrayOf(1,1,1,1,1,1,1), '9' to intArrayOf(1,1,1,1,0,1,1)
    )
    Canvas(modifier){
        val digitW=size.width/3f
        val h=size.height*.88f
        val top=(size.height-h)/2f
        val t=digitW*.105f
        val inset=t*.65f
        digits.forEachIndexed { index,ch ->
            val x=index*digitW
            val segs=listOf(
                androidx.compose.ui.geometry.Offset(x+inset,top) to androidx.compose.ui.geometry.Offset(x+digitW-inset,top+t),
                androidx.compose.ui.geometry.Offset(x+digitW-t,top+inset) to androidx.compose.ui.geometry.Offset(x+digitW,top+h/2-t/2),
                androidx.compose.ui.geometry.Offset(x+digitW-t,top+h/2+t/2) to androidx.compose.ui.geometry.Offset(x+digitW,top+h-inset),
                androidx.compose.ui.geometry.Offset(x+inset,top+h-t) to androidx.compose.ui.geometry.Offset(x+digitW-inset,top+h),
                androidx.compose.ui.geometry.Offset(x,top+h/2+t/2) to androidx.compose.ui.geometry.Offset(x+t,top+h-inset),
                androidx.compose.ui.geometry.Offset(x,top+inset) to androidx.compose.ui.geometry.Offset(x+t,top+h/2-t/2),
                androidx.compose.ui.geometry.Offset(x+inset,top+h/2-t/2) to androidx.compose.ui.geometry.Offset(x+digitW-inset,top+h/2+t/2)
            )
            segs.forEachIndexed { i,p ->
                val on=masks[ch]?.get(i)==1
                drawRect(color.copy(alpha=if(on) 1f else .075f),p.first,androidx.compose.ui.geometry.Size(p.second.x-p.first.x,p.second.y-p.first.y))
            }
        }
    }
}

@Composable
fun SpeedGauge(speed:Double,unit:String,color:Color,mode:String,clockStyle:String,lightTheme:Boolean,altitude:Double?,modifier:Modifier=Modifier){
    val dialMaxKmh=when(mode) { "Bicicleta" -> 100f; "Caminar" -> 40f; else -> 220f }
    val dialMax=if(unit=="km/h") dialMaxKmh else dialMaxKmh*0.621371f
    val animatedSpeed by androidx.compose.animation.core.animateFloatAsState(targetValue=speed.toFloat().coerceIn(0f,dialMax),animationSpec=tween(380),label="speed")
    val animatedColor by androidx.compose.animation.animateColorAsState(targetValue=color,animationSpec=tween(220),label="gaugeColor")
    val context=LocalContext.current
    var heading by remember { mutableFloatStateOf(0f) }
    DisposableEffect(context) {
        val manager=context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor=manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val listener=object:SensorEventListener {
            private val rotation=FloatArray(9)
            private val orientation=FloatArray(3)
            override fun onSensorChanged(event:SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotation,event.values)
                SensorManager.getOrientation(rotation,orientation)
                heading=((Math.toDegrees(orientation[0].toDouble()).toFloat()+360f)%360f)
            }
            override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int) {}
        }
        if(sensor!=null) manager.registerListener(listener,sensor,SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }
    Box(modifier,contentAlignment=Alignment.Center){
        if(clockStyle!="Digital") Canvas(Modifier.fillMaxSize()){
            val side=minOf(size.width,size.height)*.96f
            val cx=size.width/2f; val cy=size.height/2f
            val radius=side*.49f; val stroke=side*.024f
            // Disco exterior y centro hundido para reproducir la referencia circular.
            drawCircle(if(lightTheme) Color(0xFF111719) else Color(0xFF030405),radius=side*.49f,center=Offset(cx,cy))
            drawCircle(if(lightTheme) Color(0xFF252A2C) else Color(0xFF111315),radius=radius*.515f,center=Offset(cx,cy))
            val start=135f; val sweep=270f
            val progress=(animatedSpeed/dialMax).coerceIn(0f,1f)
            val ringSize=androidx.compose.ui.geometry.Size(radius*2,radius*2)
            val base=if(lightTheme) Color(0xFF8C9A96) else Color(0xFF18201E)
            val spectrumColors=listOf(Color(0xFF00D98B),Color(0xFFFF4FA3),Color(0xFF9B59E8),Color(0xFF55D9F2),Color(0xFF2563EB),Color(0xFFFF8A24),Color(0xFFFF3030))
            val segmentSweep=sweep/spectrumColors.size
            val spectrumWidth=stroke*if(clockStyle=="Sport") 3.0f else 2.4f
            spectrumColors.forEachIndexed { index, segmentColor ->
                val segmentStart=start+index*segmentSweep
                drawArc(segmentColor,segmentStart,segmentSweep+.35f,false,Offset(cx-radius,cy-radius),ringSize,style=Stroke(spectrumWidth,cap=StrokeCap.Round))
                drawArc(segmentColor.copy(alpha=.28f),segmentStart,segmentSweep+.35f,false,Offset(cx-radius,cy-radius),ringSize,style=Stroke(stroke*1.35f,cap=StrokeCap.Round))
            }
            if(progress>0f){ drawArc(animatedColor.copy(alpha=.10f),start,sweep*progress,false,Offset(cx-radius,cy-radius),ringSize,style=Stroke(stroke*10f,cap=StrokeCap.Round)); drawArc(animatedColor.copy(alpha=.30f),start,sweep*progress,false,Offset(cx-radius,cy-radius),ringSize,style=Stroke(stroke*5f,cap=StrokeCap.Round)); drawArc(animatedColor,start,sweep*progress,false,Offset(cx-radius,cy-radius),ringSize,style=Stroke(stroke*1.8f,cap=StrokeCap.Round)) }
            drawArc(animatedColor,start,sweep*progress,false,Offset(cx-radius,cy-radius),ringSize,style=Stroke(stroke*if(clockStyle=="Sport") 1.8f else 2.2f,cap=StrokeCap.Round))
            val tickCount=if(clockStyle=="Sport") 72 else 24
            for(i in 0..tickCount){
                val a=Math.toRadians((start+i*(sweep/tickCount)).toDouble()); val major=i%(tickCount/12)==0
                val p1=Offset(cx+kotlin.math.cos(a).toFloat()*(radius-stroke*.8f),cy+kotlin.math.sin(a).toFloat()*(radius-stroke*.8f))
                val p2=Offset(cx+kotlin.math.cos(a).toFloat()*(radius-if(major) side*.085f else side*.045f),cy+kotlin.math.sin(a).toFloat()*(radius-if(major) side*.085f else side*.045f))
                drawLine(if(major) (if(lightTheme) Color(0xFF17211F) else Color(0xFFD6E2DF)) else (if(lightTheme) Color(0xFF75827F) else Color(0xFF52615F)),p1,p2,if(major) 2.7f else 1.2f)
            }
            val labelPaint=android.graphics.Paint().apply{isAntiAlias=true;textAlign=android.graphics.Paint.Align.CENTER;textSize=side*.057f;typeface=android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);setColor(if(lightTheme) android.graphics.Color.rgb(245,248,247) else android.graphics.Color.rgb(245,248,247));setShadowLayer(3f,0f,1f,android.graphics.Color.BLACK)}
            val native=drawContext.canvas.nativeCanvas
            val labelStep=if(dialMaxKmh==220f) (if(unit=="km/h") 20 else 10) else if(dialMaxKmh==100f) (if(unit=="km/h") 10 else 5) else (if(unit=="km/h") 5 else 2)
            val labelRadius=radius-side*.145f
            val labels=if(clockStyle=="Minimal") listOf(0,dialMax.toInt()/2,dialMax.toInt()) else (0..(dialMax.toInt()/labelStep)).map{it*labelStep}
            labels.forEach { value ->
                val la=Math.toRadians((start+sweep*(value/dialMax)).toDouble())
                val tx=cx+kotlin.math.cos(la).toFloat()*labelRadius
                val ty=cy+kotlin.math.sin(la).toFloat()*labelRadius+labelPaint.textSize*.35f
                native.drawText(value.toString(),tx,ty,labelPaint)
            }
            if(clockStyle!="Digital") {
            val angle=Math.toRadians((start+sweep*progress).toDouble())
            val tip=Offset(cx+kotlin.math.cos(angle).toFloat()*(radius*.76f),cy+kotlin.math.sin(angle).toFloat()*(radius*.76f))
            drawLine(animatedColor.copy(alpha=.20f),Offset(cx,cy),tip,strokeWidth=side*.045f,cap=StrokeCap.Round)
            drawLine(animatedColor,Offset(cx,cy),tip,strokeWidth=side*.012f,cap=StrokeCap.Round)
            drawCircle(if(lightTheme) Color(0xFFE2E9E6) else Color(0xFF10191A),side*.052f,Offset(cx,cy)); drawCircle(animatedColor,side*.027f,Offset(cx,cy))
            }
        }
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
            if(clockStyle=="Digital") {
                CasioDigits(speed.toInt(),animatedColor,Modifier.fillMaxWidth(.88f).height(112.dp))
            } else {
                Text(speed.toInt().toString(),fontSize=80.sp,fontWeight=FontWeight.Black,color=animatedColor,letterSpacing=(-4).sp,maxLines=1)
            }
            Text(unit,modifier=Modifier.offset(y=if(clockStyle=="Digital") 0.dp else (-17).dp),color=animatedColor,fontSize=if(clockStyle=="Digital") 20.sp else 16.sp,fontWeight=FontWeight.Black,letterSpacing=if(clockStyle=="Digital") 2.sp else 3.sp)
            if(clockStyle!="Digital") {
                Spacer(Modifier.height(7.dp))
                Text("0  —  ${dialMax.toInt()}",color=if(lightTheme) Color(0xFF53625F) else Color(0xFF82918E),fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=2.sp)
            }
            Spacer(Modifier.height(18.dp))
            Icon(when(mode) { "Bicicleta" -> Icons.Filled.PedalBike; "Caminar" -> Icons.Filled.DirectionsWalk; else -> Icons.Filled.DirectionsCar },contentDescription=mode,tint=Color(0xFFB9C2C5),modifier=Modifier.size(30.dp))
        }
        Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(start=0.dp,end=0.dp,top=0.dp,bottom=8.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
            Column(horizontalAlignment=Alignment.Start){
                Text("ALTITUD",color=Color(0xFF9BA7AB),fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp)
                Text(if(altitude!=null && altitude.isFinite()) "%.1f".format(altitude) else "--",color=Color(0xFFF0F2F3),fontSize=22.sp,fontWeight=FontWeight.Bold)
                Text("m",color=Color(0xFF9BA7AB),fontSize=11.sp)
            }
            Column(Modifier.offset(x=36.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Box(Modifier.size(58.dp).background(Color(0xFF080A0B),CircleShape).border(1.dp,Color(0xFF596268),CircleShape),contentAlignment=Alignment.Center){
                    Box(Modifier.fillMaxSize().rotate(-heading)){
                        Text("N",Modifier.align(Alignment.TopCenter).padding(top=2.dp),color=Color(0xFFFF5A5A),fontSize=10.sp,fontWeight=FontWeight.Black)
                        Text("S",Modifier.align(Alignment.BottomCenter).padding(bottom=2.dp),color=Color(0xFFE1E5E7),fontSize=10.sp,fontWeight=FontWeight.Bold)
                        Text("E",Modifier.align(Alignment.CenterEnd).padding(end=3.dp),color=Color(0xFFE1E5E7),fontSize=10.sp,fontWeight=FontWeight.Bold)
                        Text("W",Modifier.align(Alignment.CenterStart).padding(start=3.dp),color=Color(0xFFE1E5E7),fontSize=10.sp,fontWeight=FontWeight.Bold)
                    }
                    Icon(Icons.Filled.Navigation,contentDescription="Dirección de brújula",tint=Color(0xFFE1E5E7),modifier=Modifier.size(20.dp).rotate(-heading))
                }
                Text("${heading.toInt()}°",color=Color(0xFFB8C1C4),fontSize=9.sp,fontWeight=FontWeight.Bold)
            }
        }
    }
}

private val EsriSatelliteTileSource = object : OnlineTileSourceBase(
    "EsriWorldImagery", 0, 19, 256, ".jpg",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/")
) {
    override fun getTileURLString(pMapTileIndex: Long): String =
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/${MapTileIndex.getZoom(pMapTileIndex)}/${MapTileIndex.getY(pMapTileIndex)}/${MapTileIndex.getX(pMapTileIndex)}"
}

@Composable
fun LiveRouteMap(points:List<Pair<Double,Double>>,current:Pair<Double,Double>?,bearing:Float,destination:Pair<Double,Double>?,onDestination:(Pair<Double,Double>?)->Unit,modifier:Modifier=Modifier,stops:List<StopPoint> = emptyList(),satellite:Boolean=false){
    val ctx=LocalContext.current
    val map=remember {
        Configuration.getInstance().load(ctx,android.preference.PreferenceManager.getDefaultSharedPreferences(ctx))
        Configuration.getInstance().userAgentValue=ctx.packageName
        MapView(ctx).apply { setTileSource(TileSourceFactory.MAPNIK); setMultiTouchControls(true); setUseDataConnection(true); isTilesScaledToDpi=true; controller.setZoom(14.5) }
    }
    AndroidView(factory={map},modifier=modifier,update={view->
        view.setTileSource(if(satellite) EsriSatelliteTileSource else TileSourceFactory.MAPNIK)
        view.overlays.clear()
        view.overlays.add(CopyrightOverlay(ctx))
        view.overlays.add(MapEventsOverlay(ctx,object:MapEventsReceiver{
            override fun singleTapConfirmedHelper(p:GeoPoint):Boolean { onDestination(Pair(p.latitude,p.longitude)); return true }
            override fun longPressHelper(p:GeoPoint):Boolean { onDestination(Pair(p.latitude,p.longitude)); return true }
        }))
        if(points.isNotEmpty()){
            val geo=points.map{GeoPoint(it.first,it.second)}
            val line=Polyline().apply { setPoints(geo); outlinePaint.color=android.graphics.Color.rgb(0,229,160); outlinePaint.strokeWidth=9f }
            view.overlays.add(line)
            val marker=Marker(view).apply { position=geo.last(); title="Posición actual"; snippet="Último punto GPS registrado"; setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_BOTTOM) }
            view.overlays.add(marker)
        }
        if(current!=null){
            val here=GeoPoint(current.first,current.second)
            val currentMarker=Marker(view).apply { position=here; title="Mi ubicación"; snippet="Dirección de marcha: ${bearing.toInt()}°"; rotation=bearing; setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_CENTER) }
            view.overlays.add(currentMarker)
            if(points.isEmpty()) view.controller.setZoom(16.0)
            view.controller.animateTo(here)
        } else if(points.isEmpty()) { view.controller.setZoom(3.0); view.controller.setCenter(GeoPoint(20.0,0.0)) }
        stops.forEachIndexed { index, stop ->
            val stopPoint = GeoPoint(stop.latitude, stop.longitude)
            view.overlays.add(Marker(view).apply {
                position = stopPoint
                title = "Parada ${index + 1}"
                snippet = "Detenido ${stop.durationSeconds} segundos"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setIcon(android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(android.graphics.Color.rgb(255, 75, 75))
                    setStroke(4, android.graphics.Color.WHITE)
                    setSize(34, 34)
                })
            })
        }
        if(destination!=null){
            val target=GeoPoint(destination.first,destination.second)
            view.overlays.add(Marker(view).apply{position=target;title="Destino marcado";setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_BOTTOM)})
            if(current!=null){val route=Polyline().apply{setPoints(listOf(GeoPoint(current.first,current.second),target));outlinePaint.color=android.graphics.Color.rgb(216,177,90);outlinePaint.strokeWidth=6f};view.overlays.add(route)}
        }
        view.invalidate()
    })
    DisposableEffect(map){ map.onResume(); onDispose { map.onPause(); map.onDetach() } }
}
class GpsTrackingService : Service() {
    private lateinit var fused: FusedLocationProviderClient
    private var callback: LocationCallback? = null
    override fun onCreate() {
        super.onCreate()
        fused = LocationServices.getFusedLocationProviderClient(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Seguimiento GPS", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notification = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this))
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("SpeedMaster GPS está registrando")
            .setContentText("Seguimiento GPS activo en segundo plano")
            .setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).build()
        startForeground(NOTIFICATION_ID, notification)
        beginUpdates()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (callback == null) beginUpdates()
        return START_STICKY
    }
    @Suppress("MissingPermission")
    private fun beginUpdates() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) { stopSelf(); return }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L).setMinUpdateIntervalMillis(500L).build()
        callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) { result.locations.forEach { fix -> val copy=Location(fix); latestLocation=copy; pendingLocations.offer(copy) } }
        }
        fused.requestLocationUpdates(request, callback!!, Looper.getMainLooper())
    }
    override fun onDestroy() {
        callback?.let { fused.removeLocationUpdates(it) }
        callback = null
        latestLocation = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object {
        const val ACTION_START = "com.speedmaster.gps.START_TRACKING"
        const val ACTION_STOP = "com.speedmaster.gps.STOP_TRACKING"
        private const val CHANNEL_ID = "speedmaster_gps_tracking"
        private const val NOTIFICATION_ID = 7312
    }
}
