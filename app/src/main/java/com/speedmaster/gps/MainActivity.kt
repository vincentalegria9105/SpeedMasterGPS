package com.speedmaster.gps

import android.Manifest
import android.content.Context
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.DisposableEffect
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import androidx.core.content.ContextCompat
import com.google.android.gms.location.*
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

private val Black = Color(0xFF050708)
private val Panel = Color(0xFF101619)
private val Green = Color(0xFF00E5A0)
private val Gold = Color(0xFFD8B15A)
private val Muted = Color(0xFF8B9A98)
data class Trip(val date:String,val mode:String,val distance:Double,val avg:Double,val max:Double,val seconds:Long)

class MainActivity : ComponentActivity() {
    private lateinit var fused: FusedLocationProviderClient
    private var locationCb: LocationCallback? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants -> if (grants.values.any { it }) startGps() }
    override fun onCreate(savedInstanceState:Bundle?) { super.onCreate(savedInstanceState); fused=LocationServices.getFusedLocationProviderClient(this); setContent { SpeedApp(this,::startGps,::stopGps,::askLocation) } }
    private fun askLocation() { permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)) }
    @Suppress("MissingPermission")
    private fun startGps() {
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) { askLocation(); return }
        val req=LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY,1000).setMinUpdateIntervalMillis(500).build()
        locationCb=object:LocationCallback(){ override fun onLocationResult(result:LocationResult){ result.lastLocation?.let { latestLocation=it } } }
        fused.requestLocationUpdates(req,locationCb!!,Looper.getMainLooper())
    }
    private fun stopGps(){ locationCb?.let { fused.removeLocationUpdates(it) }; locationCb=null }
    override fun onDestroy(){ stopGps(); super.onDestroy() }
}
@Volatile private var latestLocation:Location?=null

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
    var points by remember { mutableStateOf(listOf<Pair<Double,Double>>()) }
    var lastTime by remember { mutableLongStateOf(0L) }
    var lastLoc by remember { mutableStateOf<Location?>(null) }
    LaunchedEffect(running) { while(running) {
        kotlinx.coroutines.delay(1000)
        val l=latestLocation
        if(l!=null && l.hasAccuracy() && l.accuracy<45) {
            val raw=l.speed.toDouble()*3.6
            if(raw<260) {
                speed=if(raw<2.0) 0.0 else raw
                maxSpeed=max(maxSpeed,speed)
                if(lastLoc!=null && l.time!=lastTime) { val d=lastLoc!!.distanceTo(l).toDouble()/1000.0; if(d<0.15 && d>0.0002) distance+=d }
                lastLoc=l; lastTime=l.time
                points=(points+Pair(l.latitude,l.longitude)).takeLast(1500)
                if(alertEnabled && speed>=alert) (ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.vibrate(VibrationEffect.createOneShot(180,VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
        seconds++
    } }
    val display=if(unit=="km/h") speed else speed*0.621371
    val mainMax=if(unit=="km/h") maxSpeed else maxSpeed*0.621371
    val avgKmh=if(seconds>0) distance*3600.0/seconds else 0.0
    val mainAvg=if(unit=="km/h") avgKmh else avgKmh*0.621371
    val edge=when { speed<8 -> Color(0xFFFFD43B); speed<21 -> Color(0xFFB56BFF); speed<51 -> Color(0xFF56D8FF); speed<81 -> Color(0xFF347BFF); speed<101 -> Color(0xFFFF963C); speed<130 -> Color(0xFFFF3C4F); else -> Color(0xFFFF172B) }
    val color=if(running) edge else Green
    MaterialTheme(colorScheme=darkColorScheme(primary=Green,background=Black,surface=Panel)) {
        Column(Modifier.fillMaxSize().background(Black).padding(horizontal=16.dp)) {
            Row(Modifier.fillMaxWidth().padding(top=18.dp,bottom=14.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).background(Color(0xFF111A18),CircleShape).border(1.dp,Gold,CircleShape),contentAlignment=Alignment.Center){ Icon(Icons.Filled.Speed,null,tint=Gold) }
                Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)){ Text("SPEEDMASTER",color=Color.White,fontWeight=FontWeight.Black,letterSpacing=2.sp); Text("GPS PERFORMANCE",color=Gold,fontSize=9.sp,letterSpacing=2.sp) }
                Icon(Icons.Filled.GpsFixed,null,tint=Green)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){ listOf("Medidor","Mapa","Recorridos","Ajustes").forEach { t -> Box(Modifier.weight(1f).background(if(tab==t) Color(0xFF173128) else Panel,RoundedCornerShape(12.dp)).clickable{tab=t}.padding(vertical=11.dp),contentAlignment=Alignment.Center){ Text(t,color=if(tab==t) Green else Muted,fontSize=12.sp,fontWeight=FontWeight.SemiBold) } } }
            Spacer(Modifier.height(14.dp))
            when(tab) {
                "Medidor" -> {
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()){ listOf("Carro","Bicicleta","Caminar").forEach { m -> Box(Modifier.weight(1f).background(if(mode==m) Color(0xFF1B2B27) else Panel,RoundedCornerShape(10.dp)).clickable{mode=m}.padding(10.dp),contentAlignment=Alignment.Center){ Text(m,color=if(mode==m) Green else Muted,fontSize=12.sp) } } }
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().weight(1f).border(2.dp,color.copy(alpha=if(speed>=130) 0.95f else 0.55f),RoundedCornerShape(26.dp)).shadow(14.dp,RoundedCornerShape(26.dp),ambientColor=color.copy(alpha=0.14f),spotColor=color.copy(alpha=0.14f)).background(Panel,RoundedCornerShape(26.dp)).padding(14.dp)) {
                        Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){ Text(if(running) "GPS ACTIVO" else "LISTO PARA MEDIR",color=if(running) Green else Muted,fontSize=10.sp,letterSpacing=1.5.sp); Text(if(speed>=130) "⚠ ALERTA" else "● GPS",color=if(speed>=130) Color.Red else Muted,fontSize=10.sp) }
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment=Alignment.CenterVertically){ Text(if(unit=="km/h") "km/h" else "mph",color=Gold,fontSize=13.sp); Spacer(Modifier.width(7.dp)); Text("·",color=Muted); Spacer(Modifier.width(7.dp)); Text("%.1f %s".format(if(unit=="km/h") display*0.621371 else display/0.621371,if(unit=="km/h") "mph" else "km/h"),color=Muted,fontSize=12.sp) }
                            SpeedGauge(speed=display, unit=unit, color=edge, modifier=Modifier.fillMaxWidth().height(220.dp))
                            Text("VELOCIDAD ACTUAL",fontSize=10.sp,color=Muted,letterSpacing=2.sp)
                            Spacer(Modifier.height(12.dp))
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                MetricCard("MÁXIMA","%.1f".format(mainMax),unit,Icons.Filled.TrendingUp,edge,Modifier.weight(1f))
                                MetricCard("PROMEDIO","%.1f".format(mainAvg),unit,Icons.Filled.ShowChart,Green,Modifier.weight(1f))
                                MetricCard("DISTANCIA","%.2f".format(distance),"km",Icons.Filled.Route,Gold,Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(16.dp))
                            RouteCanvas(points,Modifier.fillMaxWidth().weight(1f).background(Color(0xFF0A1112),RoundedCornerShape(14.dp)))
                            Spacer(Modifier.height(12.dp))
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                Button(onClick={ if(!running){ if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(ctx,Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) ask() else {running=true;start()} } else { running=false;stop(); if(distance>0.001){ val sdf=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault()); trips=trips+Trip(sdf.format(Date()),mode,distance,avgKmh,maxSpeed,seconds); saveTrips(ctx,trips) } } },modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=if(running) Color(0xFF57232B) else Green)){ Icon(if(running) Icons.Filled.Stop else Icons.Filled.PlayArrow,null); Spacer(Modifier.width(5.dp)); Text(if(running) "FINALIZAR" else "INICIAR",color=if(running) Color.White else Black,fontWeight=FontWeight.Bold) }
                                OutlinedButton(onClick={hud=!hud},modifier=Modifier.weight(1f)){ Icon(Icons.Filled.Navigation,null); Spacer(Modifier.width(5.dp)); Text(if(hud) "HUD ON" else "MODO HUD") }
                            }
                            if(hud){ Spacer(Modifier.height(8.dp)); Text("HUD: usa un soporte estable; no manipules la pantalla mientras conduces.",color=Gold,fontSize=10.sp,textAlign=TextAlign.Center) }
                        }
                    }
                    Spacer(Modifier.height(10.dp)); Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
                        Icon(Icons.Filled.Timer,null,tint=Gold,modifier=Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("TIEMPO DE VIAJE  %02d:%02d:%02d".format(seconds/3600,(seconds/60)%60,seconds%60),color=Muted,fontSize=10.sp,letterSpacing=1.sp)
                    }
                }
                "Mapa" -> {
                    Text("MAPA EN TIEMPO REAL",color=Gold,fontWeight=FontWeight.Bold,fontSize=13.sp,letterSpacing=1.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(if(points.isEmpty()) "Inicia un recorrido para dibujar tu ruta GPS." else "Ruta GPS · " + points.size + " puntos registrados",color=Muted,fontSize=11.sp)
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().weight(1f).border(1.dp,Color(0xFF24413B),RoundedCornerShape(20.dp)).background(Panel,RoundedCornerShape(20.dp)).padding(4.dp)) { LiveRouteMap(points,Modifier.fillMaxSize()) }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        MetricCard("DISTANCIA","%.2f".format(distance),"km",Icons.Filled.Route,Gold,Modifier.weight(1f))
                        MetricCard("MÁXIMA","%.1f".format(maxSpeed),"km/h",Icons.Filled.TrendingUp,edge,Modifier.weight(1f))
                    }
                }
                "Recorridos" -> {
                    Text("HISTORIAL DE VIAJES",color=Gold,fontWeight=FontWeight.Bold,fontSize=13.sp,letterSpacing=1.sp); Spacer(Modifier.height(10.dp))
                    if(trips.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){ Text("Tus recorridos guardados aparecerán aquí.",color=Muted) }
                    else LazyColumn(verticalArrangement=Arrangement.spacedBy(9.dp)){ items(trips.reversed()){ t -> Card(colors=CardDefaults.cardColors(containerColor=Panel),shape=RoundedCornerShape(15.dp)){ Column(Modifier.padding(14.dp)){ Text(t.date,color=Gold,fontSize=11.sp); Text("${t.mode}  •  %.2f km".format(t.distance),color=Color.White,fontWeight=FontWeight.Bold); Text("Promedio %.1f km/h   ·   Máxima %.1f km/h   ·   %d min".format(t.avg,t.max,t.seconds/60),color=Muted,fontSize=11.sp) } } } }
                }
                else -> {
                    Text("PREFERENCIAS",color=Gold,fontWeight=FontWeight.Bold,letterSpacing=1.sp); Spacer(Modifier.height(12.dp))
                    Card(colors=CardDefaults.cardColors(containerColor=Panel)){ Column(Modifier.padding(16.dp)){
                        Text("Unidad principal",color=Color.White); Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){ listOf("km/h","mph").forEach { u -> OutlinedButton(onClick={unit=u}){ Text(u,color=if(unit==u) Green else Muted) } } }
                        HorizontalDivider(color=Color.DarkGray,modifier=Modifier.padding(vertical=12.dp))
                        Text("Alerta de velocidad · km/h",color=Color.White); Row(verticalAlignment=Alignment.CenterVertically){ Slider(value=alert.toFloat(),onValueChange={alert=it.toInt()},valueRange=40f..180f,modifier=Modifier.weight(1f)); Text("$alert",color=Gold) }
                        Row(verticalAlignment=Alignment.CenterVertically){ Text("Activar vibración",color=Color.White,modifier=Modifier.weight(1f)); Switch(checked=alertEnabled,onCheckedChange={alertEnabled=it}) }
                    } }
                    Spacer(Modifier.height(12.dp)); Text("Colores por velocidad (km/h): amarillo 0–7 · morado 8–20 · celeste 21–50 · azul 51–80 · naranja 81–100 · rojo 101–129 · rojo alerta ≥130.",color=Muted,fontSize=11.sp)
                    Spacer(Modifier.height(12.dp)); Text("SpeedMaster GPS · AMOLED Edition 1.0",color=Gold,fontSize=11.sp)
                }
            }
        }
    }
}
@Composable fun Metric(label:String,value:String){ Column(horizontalAlignment=Alignment.CenterHorizontally){ Text(value,color=Color.White,fontSize=16.sp,fontWeight=FontWeight.Bold); Text(label,color=Muted,fontSize=8.sp,letterSpacing=1.sp) } }
@Composable fun RouteCanvas(points:List<Pair<Double,Double>>,modifier:Modifier=Modifier){ Canvas(modifier){ drawLine(Color(0xFF263936),Offset(size.width*.08f,size.height*.5f),Offset(size.width*.92f,size.height*.5f),strokeWidth=1f); drawLine(Color(0xFF263936),Offset(size.width*.5f,size.height*.08f),Offset(size.width*.5f,size.height*.92f),strokeWidth=1f); if(points.size>1){ val xs=points.map{it.first.toFloat()}; val ys=points.map{it.second.toFloat()}; val minX=xs.minOrNull()!!; val maxX=xs.maxOrNull()!!; val minY=ys.minOrNull()!!; val maxY=ys.maxOrNull()!!; val dx=(maxX-minX).coerceAtLeast(.0001f); val dy=(maxY-minY).coerceAtLeast(.0001f); val p=Path(); points.forEachIndexed{i,v-> val x=size.width*.12f+(v.first.toFloat()-minX)/dx*size.width*.76f; val y=size.height*.12f+(v.second.toFloat()-minY)/dy*size.height*.76f; if(i==0)p.moveTo(x,y) else p.lineTo(x,y) }; drawPath(p,Green,style=Stroke(width=4f,cap=StrokeCap.Round)); val v=points.last(); drawCircle(Gold,7f,Offset(size.width*.12f+(v.first.toFloat()-minX)/dx*size.width*.76f,size.height*.12f+(v.second.toFloat()-minY)/dy*size.height*.76f)) } else { drawCircle(Green,4f,Offset(size.width/2,size.height/2)) } } }
private fun loadTrips(c:Context):List<Trip> = try { Gson().fromJson(c.getSharedPreferences("speedmaster",0).getString("trips","[]"),object:TypeToken<List<Trip>>(){}.type) ?: emptyList() } catch(_:Exception){ emptyList() }
private fun saveTrips(c:Context,t:List<Trip>){ c.getSharedPreferences("speedmaster",0).edit().putString("trips",Gson().toJson(t)).apply() }


@Composable
fun MetricCard(label:String,value:String,unit:String,icon:androidx.compose.ui.graphics.vector.ImageVector,accent:Color,modifier:Modifier=Modifier){
    Column(modifier.background(Color(0xFF0B1113),RoundedCornerShape(15.dp)).border(1.dp,Color(0xFF1D2B2D),RoundedCornerShape(15.dp)).padding(horizontal=10.dp,vertical=12.dp),horizontalAlignment=Alignment.Start){
        Row(verticalAlignment=Alignment.CenterVertically){
            Icon(icon,null,tint=accent,modifier=Modifier.size(14.dp))
            Spacer(Modifier.width(5.dp))
            Text(label,color=Muted,fontSize=8.sp,letterSpacing=.7.sp,fontWeight=FontWeight.Bold)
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
fun SpeedGauge(speed:Double,unit:String,color:Color,modifier:Modifier=Modifier){
    val animatedSpeed by androidx.compose.animation.core.animateFloatAsState(targetValue=speed.toFloat().coerceIn(0f,220f),animationSpec=tween(450),label="speed")
    val animatedColor by androidx.compose.animation.animateColorAsState(targetValue=color,animationSpec=tween(350),label="gaugeColor")
    Box(modifier){
      Canvas(Modifier.fillMaxSize()){
        val side=minOf(size.width,size.height)
        val cx=size.width/2f
        val cy=size.height/2f
        val radius=side*.405f
        val stroke=side*.035f
        val start=135f
        val sweep=270f
        drawArc(Color(0xFF263234),start,sweep,false,
            topLeft=Offset(cx-radius,cy-radius),size=androidx.compose.ui.geometry.Size(radius*2,radius*2),
            style=Stroke(stroke,cap=StrokeCap.Round))
        drawArc(animatedColor,start,sweep*(animatedSpeed/220f),false,
            topLeft=Offset(cx-radius,cy-radius),size=androidx.compose.ui.geometry.Size(radius*2,radius*2),
            style=Stroke(stroke*1.7f,cap=StrokeCap.Round))
        drawArc(animatedColor.copy(alpha=.18f),start,sweep*(animatedSpeed/220f),false,
            topLeft=Offset(cx-radius,cy-radius),size=androidx.compose.ui.geometry.Size(radius*2,radius*2),
            style=Stroke(stroke*3.4f,cap=StrokeCap.Round))
        for(i in 0..44){
            val a=Math.toRadians((start+i*(sweep/44f)).toDouble())
            val major=i%4==0
            val r1=radius+if(major) 1f else 4f
            val r2=radius+if(major) -side*.055f else -side*.025f
            val p1=Offset(cx+kotlin.math.cos(a).toFloat()*r1,cy+kotlin.math.sin(a).toFloat()*r1)
            val p2=Offset(cx+kotlin.math.cos(a).toFloat()*r2,cy+kotlin.math.sin(a).toFloat()*r2)
            drawLine(if(major) Color(0xFFB6C6C3) else Color(0xFF52615F),p1,p2,if(major) 2.2f else 1f)
        }
        val angle=Math.toRadians((start+sweep*(animatedSpeed/220f)).toDouble())
        val tip=Offset(cx+kotlin.math.cos(angle).toFloat()*(radius*.78f),cy+kotlin.math.sin(angle).toFloat()*(radius*.78f))
        drawLine(animatedColor,Offset(cx,cy),tip,strokeWidth=side*.012f,cap=StrokeCap.Round)
        drawCircle(animatedColor.copy(alpha=.20f),side*.045f,Offset(cx,cy))
        drawCircle(animatedColor,side*.025f,Offset(cx,cy))
    }
      Column(Modifier.fillMaxSize(), horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.Center){
        Text(speed.toInt().toString(),fontSize=65.sp,fontWeight=FontWeight.Light,color=Color.White,letterSpacing=(-3).sp)
        Text(unit,color=animatedColor,fontSize=15.sp,fontWeight=FontWeight.Bold,letterSpacing=2.sp)
      }
    }
}

@Composable
fun LiveRouteMap(points:List<Pair<Double,Double>>,modifier:Modifier=Modifier){
    val ctx=LocalContext.current
    val map=remember {
        Configuration.getInstance().userAgentValue=ctx.packageName
        MapView(ctx).apply { setTileSource(TileSourceFactory.MAPNIK); setMultiTouchControls(true); controller.setZoom(14.5) }
    }
    AndroidView(factory={map},modifier=modifier,update={view->
        view.overlays.clear()
        view.overlays.add(CopyrightOverlay(ctx))
        if(points.isNotEmpty()){
            val geo=points.map{GeoPoint(it.first,it.second)}
            val line=Polyline().apply { setPoints(geo); outlinePaint.color=android.graphics.Color.rgb(0,229,160); outlinePaint.strokeWidth=9f }
            view.overlays.add(line)
            val marker=Marker(view).apply { position=geo.last(); title="Posición actual"; snippet="Último punto GPS registrado"; setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_BOTTOM) }
            view.overlays.add(marker)
            view.controller.animateTo(geo.last())
        } else { view.controller.setZoom(3.0); view.controller.setCenter(GeoPoint(20.0,0.0)) }
        view.invalidate()
    })
    DisposableEffect(map){ onDispose { map.onDetach() } }
}