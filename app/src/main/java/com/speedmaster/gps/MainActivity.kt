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
    MaterialTheme(colorScheme=darkColorScheme(primary=Green,background=Black,surface=Panel)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF030506)).padding(horizontal=15.dp)) {
            Row(Modifier.fillMaxWidth().padding(top=12.dp,bottom=10.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).background(Color(0xFF101A19),CircleShape).border(1.dp,Gold,CircleShape),contentAlignment=Alignment.Center){ Icon(Icons.Filled.Speed,null,tint=Gold,modifier=Modifier.size(23.dp)) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)){
                    Text("SPEEDMASTER",color=Color.White,fontWeight=FontWeight.Black,letterSpacing=2.4.sp,fontSize=19.sp)
                    Text("GPS  •  PERFORMANCE",color=Gold,fontSize=9.sp,letterSpacing=2.1.sp,fontWeight=FontWeight.Bold)
                }
                Column(horizontalAlignment=Alignment.End){
                    Icon(Icons.Filled.GpsFixed,null,tint=if(running) edge else Green,modifier=Modifier.size(23.dp))
                    Text(if(running) "GPS ACTIVO" else "GPS LISTO",color=Muted,fontSize=8.sp,letterSpacing=1.sp)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when(tab) {
                    "Medidor" -> PremiumDashboard(mode, { mode=it }, running, display, unit, mainMax, mainAvg, distance, seconds, edge, hud, {hud=!hud}) {
                        if(!running){
                            if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(ctx,Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) ask()
                            else { running=true; start() }
                        } else {
                            running=false; stop()
                            if(distance>0.001){
                                val sdf=SimpleDateFormat("dd/MM/yyyy HH:mm",Locale.getDefault())
                                trips=trips+Trip(sdf.format(Date()),mode,distance,avgKmh,maxSpeed,seconds)
                                saveTrips(ctx,trips)
                            }
                        }
                    }
                    "Mapa" -> Column(Modifier.fillMaxSize().padding(bottom=8.dp)){
                        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                            Column { Text("MAPA EN DIRECTO",color=Gold,fontWeight=FontWeight.Bold,fontSize=12.sp,letterSpacing=1.7.sp); Text(if(points.isEmpty()) "Esperando señal GPS" else points.size.toString()+" puntos de ruta",color=Muted,fontSize=10.sp) }
                            Icon(Icons.Filled.MyLocation,null,tint=Green)
                        }
                        Box(Modifier.weight(1f).fillMaxWidth().border(1.dp,Color(0xFF24413B),RoundedCornerShape(22.dp)).background(Panel,RoundedCornerShape(22.dp)).padding(3.dp)){ LiveRouteMap(points,Modifier.fillMaxSize()) }
                        Row(Modifier.fillMaxWidth().padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            MetricCard("DISTANCIA","%.2f".format(distance),"km",Icons.Filled.Route,Gold,Modifier.weight(1f))
                            MetricCard("MÁXIMA","%.1f".format(maxSpeed),"km/h",Icons.Filled.TrendingUp,edge,Modifier.weight(1f))
                        }
                    }
                    "Recorridos" -> Column(Modifier.fillMaxSize().padding(top=12.dp)){
                        Text("TUS RECORRIDOS",color=Gold,fontWeight=FontWeight.Bold,fontSize=13.sp,letterSpacing=1.8.sp)
                        Text("Historial guardado en este dispositivo",color=Muted,fontSize=11.sp)
                        Spacer(Modifier.height(12.dp))
                        if(trips.isEmpty()) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){ Column(horizontalAlignment=Alignment.CenterHorizontally){ Icon(Icons.Filled.Route,null,tint=Muted,modifier=Modifier.size(38.dp)); Spacer(Modifier.height(10.dp)); Text("Todavía no hay recorridos",color=Color.White,fontWeight=FontWeight.SemiBold); Text("Tus viajes aparecerán aquí al finalizarlos.",color=Muted,fontSize=11.sp) } }
                        else LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)){ items(trips.reversed()){ t ->
                            Row(Modifier.fillMaxWidth().background(Color(0xFF0B1214),RoundedCornerShape(17.dp)).border(1.dp,Color(0xFF1B292B),RoundedCornerShape(17.dp)).padding(15.dp),verticalAlignment=Alignment.CenterVertically){
                                Box(Modifier.size(40.dp).background(Color(0xFF132720),CircleShape),contentAlignment=Alignment.Center){ Icon(Icons.Filled.Route,null,tint=Green) }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)){
                                    Text(t.mode.uppercase(),color=Color.White,fontWeight=FontWeight.Bold,fontSize=13.sp)
                                    Text(t.date,color=Muted,fontSize=10.sp)
                                    Text("Media %.1f km/h  ·  Máxima %.1f km/h".format(t.avg,t.max),color=Muted,fontSize=10.sp)
                                }
                                Column(horizontalAlignment=Alignment.End){ Text("%.2f".format(t.distance),color=Green,fontWeight=FontWeight.Bold,fontSize=18.sp); Text("km",color=Muted,fontSize=10.sp) }
                            }
                        } }
                    }
                    else -> Column(Modifier.fillMaxSize().padding(top=12.dp)){
                        Text("AJUSTES",color=Gold,fontWeight=FontWeight.Bold,fontSize=13.sp,letterSpacing=1.8.sp)
                        Text("Configura tu experiencia de conducción",color=Muted,fontSize=11.sp)
                        Spacer(Modifier.height(14.dp))
                        Column(Modifier.fillMaxWidth().background(Color(0xFF0B1214),RoundedCornerShape(18.dp)).border(1.dp,Color(0xFF1B292B),RoundedCornerShape(18.dp)).padding(16.dp)){
                            Text("UNIDAD DE VELOCIDAD",color=Muted,fontSize=9.sp,letterSpacing=1.4.sp,fontWeight=FontWeight.Bold)
                            Spacer(Modifier.height(9.dp))
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                listOf("km/h","mph").forEach { u -> Box(Modifier.weight(1f).background(if(unit==u) Color(0xFF123328) else Color(0xFF11191B),RoundedCornerShape(12.dp)).border(1.dp,if(unit==u) Green else Color(0xFF263234),RoundedCornerShape(12.dp)).clickable{unit=u}.padding(14.dp),contentAlignment=Alignment.Center){ Text(u,color=if(unit==u) Green else Color.White,fontWeight=FontWeight.Bold) } }
                            }
                            HorizontalDivider(color=Color(0xFF263234),modifier=Modifier.padding(vertical=17.dp))
                            Text("ALERTA DE VELOCIDAD",color=Muted,fontSize=9.sp,letterSpacing=1.4.sp,fontWeight=FontWeight.Bold)
                            Row(verticalAlignment=Alignment.CenterVertically){ Slider(value=alert.toFloat(),onValueChange={alert=it.toInt()},valueRange=40f..180f,modifier=Modifier.weight(1f)); Text("$alert km/h",color=Gold,fontWeight=FontWeight.Bold,fontSize=12.sp) }
                            Row(verticalAlignment=Alignment.CenterVertically){ Text("Vibración de alerta",color=Color.White,modifier=Modifier.weight(1f)); Switch(checked=alertEnabled,onCheckedChange={alertEnabled=it}) }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("COLORES DINÁMICOS",color=Muted,fontSize=9.sp,letterSpacing=1.4.sp,fontWeight=FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth().background(Color(0xFF0B1214),RoundedCornerShape(15.dp)).padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                            listOf(Color(0xFFFFD43B),Color(0xFFB56BFF),Color(0xFF56D8FF),Color(0xFF347BFF),Color(0xFFFF963C),Color(0xFFFF3C4F)).forEach{ Box(Modifier.size(25.dp).background(it,CircleShape)) }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Los colores cambian según la velocidad en km/h, aunque la unidad de pantalla esté configurada en mph.",color=Muted,fontSize=11.sp)
                        Spacer(Modifier.height(12.dp))
                        Text("SPEEDMASTER GPS  •  AMOLED EDITION",color=Gold,fontSize=10.sp,letterSpacing=1.2.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top=8.dp,bottom=7.dp).background(Color(0xFF0B1113),RoundedCornerShape(19.dp)).border(1.dp,Color(0xFF1C292B),RoundedCornerShape(19.dp)).padding(horizontal=5.dp,vertical=6.dp),horizontalArrangement=Arrangement.SpaceEvenly){
                listOf(Triple("Medidor",Icons.Filled.Speed,"SPEED"),Triple("Mapa",Icons.Filled.Map,"MAPA"),Triple("Recorridos",Icons.Filled.Route,"VIAJES"),Triple("Ajustes",Icons.Filled.Tune,"AJUSTES")).forEach{ item ->
                    Column(Modifier.weight(1f).clickable{tab=item.first}.background(if(tab==item.first) Color(0xFF153126) else Color.Transparent,RoundedCornerShape(13.dp)).padding(vertical=7.dp),horizontalAlignment=Alignment.CenterHorizontally){
                        Icon(item.second,null,tint=if(tab==item.first) Green else Muted,modifier=Modifier.size(19.dp))
                        Spacer(Modifier.height(3.dp))
                        Text(item.third,color=if(tab==item.first) Green else Muted,fontSize=8.sp,fontWeight=FontWeight.Bold,letterSpacing=.5.sp)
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
    hud:Boolean,onHud:()->Unit,onStart:()->Unit
){
    var analog by remember { mutableStateOf(false) }
    val glow by androidx.compose.animation.animateColorAsState(edge,animationSpec=tween(280),label="speedGlow")
    Column(Modifier.fillMaxSize().padding(bottom=2.dp),horizontalAlignment=Alignment.CenterHorizontally){
        Row(Modifier.fillMaxWidth().padding(top=2.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text("SPEED",color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Bold,letterSpacing=2.sp)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Box(Modifier.size(6.dp).background(if(running) glow else Color(0xFF4D5B5C),CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(if(running) "GPS TRACKING" else "GPS STANDBY",color=Muted,fontSize=9.sp,letterSpacing=1.3.sp)
                }
            }
            Row(Modifier.background(Color(0xFF11191D),RoundedCornerShape(10.dp)).padding(3.dp)){
                listOf(false to "DIGITAL",true to "ANALOG").forEach { item ->
                    Box(Modifier.background(if(analog==item.first) Color(0xFF263A46) else Color.Transparent,RoundedCornerShape(8.dp))
                        .clickable { analog=item.first }.padding(horizontal=11.dp,vertical=8.dp)){
                        Text(item.second,color=if(analog==item.first) Color.White else Muted,fontSize=9.sp,fontWeight=FontWeight.Bold)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFF0D1418),RoundedCornerShape(12.dp)).padding(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
            listOf("Carro","Bicicleta","Caminar").forEach { m ->
                Box(Modifier.weight(1f).background(if(mode==m) Color(0xFF172B25) else Color.Transparent,RoundedCornerShape(9.dp))
                    .clickable { onMode(m) }.padding(vertical=7.dp),contentAlignment=Alignment.Center){
                    Text(m,color=if(mode==m) Green else Muted,fontSize=10.sp,fontWeight=FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Box(Modifier.fillMaxWidth().weight(1f).background(Color(0xFF070B0E),RoundedCornerShape(20.dp))
            .border(1.dp,Color(0xFF1B282D),RoundedCornerShape(20.dp)).padding(horizontal=12.dp,vertical=7.dp)){
            Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
                Row(Modifier.fillMaxWidth().padding(horizontal=4.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                    Text(if(running) "● GPS CONNECTED" else "○ WAITING FOR GPS",color=if(running) glow else Muted,fontSize=8.sp,letterSpacing=1.sp,fontWeight=FontWeight.Bold)
                    Text(if(speed>=130) "OVERSPEED" else "LIVE",color=if(speed>=130) Color(0xFFFF334F) else Muted,fontSize=8.sp,letterSpacing=1.2.sp,fontWeight=FontWeight.Bold)
                }
                Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center){
                    if(analog) AnalogSpeedGauge(speed,unit,glow,Modifier.fillMaxSize())
                    else SpeedGauge(speed,unit,glow,Modifier.fillMaxSize())
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    MetricCard("AVG SPEED","%.1f".format(average),unit,Icons.Filled.ShowChart,Color(0xFF37D7A2),Modifier.weight(1f))
                    MetricCard("MAX SPEED","%.0f".format(maxSpeed),unit,Icons.Filled.Speed,Color(0xFF45B9FF),Modifier.weight(1f))
                    MetricCard("DISTANCE","%.2f".format(distance),"km",Icons.Filled.Route,Color(0xFFFFC857),Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth().padding(top=7.dp,bottom=5.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text("TRIP TIME",color=Muted,fontSize=8.sp,letterSpacing=1.1.sp)
                        Text("%02d:%02d:%02d".format(seconds/3600,(seconds/60)%60,seconds%60),color=Color.White,fontSize=16.sp,fontWeight=FontWeight.Bold)
                    }
                    OutlinedButton(onClick=onHud,shape=RoundedCornerShape(10.dp),contentPadding=PaddingValues(horizontal=11.dp,vertical=5.dp),
                        border=androidx.compose.foundation.BorderStroke(1.dp,Color(0xFF354A56))){
                        Icon(Icons.Filled.Navigation,null,tint=Color(0xFF66AFFF),modifier=Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if(hud) "HUD ON" else "HUD",color=Color(0xFF8DBBFF),fontSize=9.sp)
                    }
                    Spacer(Modifier.width(7.dp))
                    Button(onClick=onStart,shape=RoundedCornerShape(10.dp),contentPadding=PaddingValues(horizontal=13.dp,vertical=8.dp),
                        colors=ButtonDefaults.buttonColors(containerColor=if(running) Color(0xFFB52D4A) else Color(0xFF244CCB))){
                        Icon(if(running) Icons.Filled.Stop else Icons.Filled.PlayArrow,null,tint=Color.White,modifier=Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if(running) "STOP TRIP" else "START",color=Color.White,fontSize=10.sp,fontWeight=FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun AnalogSpeedGauge(speed:Double,unit:String,color:Color,modifier:Modifier=Modifier){
    val animated by androidx.compose.animation.core.animateFloatAsState(speed.toFloat().coerceIn(0f,220f),tween(420),label="analogSpeed")
    Box(modifier,contentAlignment=Alignment.Center){
        Canvas(Modifier.fillMaxSize()){
            val side=minOf(size.width,size.height)*.88f
            val cx=size.width/2f; val cy=size.height/2f
            val r=side*.43f; val sw=side*.035f
            val start=135f; val sweep=270f
            drawArc(Color(0xFF26333B),start,sweep,false,Offset(cx-r,cy-r),androidx.compose.ui.geometry.Size(r*2,r*2),style=Stroke(sw,cap=StrokeCap.Round))
            drawArc(color.copy(alpha=.18f),start,sweep*(animated/220f),false,Offset(cx-r,cy-r),androidx.compose.ui.geometry.Size(r*2,r*2),style=Stroke(sw*3.2f,cap=StrokeCap.Round))
            drawArc(color,start,sweep*(animated/220f),false,Offset(cx-r,cy-r),androidx.compose.ui.geometry.Size(r*2,r*2),style=Stroke(sw*1.4f,cap=StrokeCap.Round))
            for(i in 0..40){
                val ang=Math.toRadians((start+i*sweep/40f).toDouble())
                val major=i%5==0
                val p1=Offset(cx+kotlin.math.cos(ang).toFloat()*(r-sw),cy+kotlin.math.sin(ang).toFloat()*(r-sw))
                val p2=Offset(cx+kotlin.math.cos(ang).toFloat()*(r-if(major) side*.11f else side*.055f),cy+kotlin.math.sin(ang).toFloat()*(r-if(major) side*.11f else side*.055f))
                drawLine(if(major) Color(0xFFCAD5DC) else Color(0xFF53616B),p1,p2,if(major) 2.2f else 1f)
            }
            val ang=Math.toRadians((start+sweep*animated/220f).toDouble())
            val tip=Offset(cx+kotlin.math.cos(ang).toFloat()*r*.78f,cy+kotlin.math.sin(ang).toFloat()*r*.78f)
            drawLine(color,Offset(cx,cy),tip,side*.018f,cap=StrokeCap.Round)
            drawCircle(Color(0xFF101820),side*.045f,Offset(cx,cy))
            drawCircle(color,side*.027f,Offset(cx,cy))
        }
        Column(horizontalAlignment=Alignment.CenterHorizontally){
            Text(speed.toInt().toString(),fontSize=49.sp,color=Color.White,fontWeight=FontWeight.Light)
            Text(unit,color=color,fontSize=13.sp,fontWeight=FontWeight.Bold,letterSpacing=2.sp)
        }
    }
}

@Composable
fun Metric(label:String,value:String){ Column(horizontalAlignment=Alignment.CenterHorizontally){ Text(value,color=Color.White,fontSize=16.sp,fontWeight=FontWeight.Bold); Text(label,color=Muted,fontSize=8.sp,letterSpacing=1.sp) } }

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