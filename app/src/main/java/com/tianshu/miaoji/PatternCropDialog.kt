package com.tianshu.miaoji

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable internal fun PatternCropDialog(source:Bitmap,busy:Boolean,error:String,reversed:Boolean=false,onDismiss:()->Unit,onConfirm:(CropTransform)->Unit){
 val ink=Color(0xff1c201d);val muted=Color(0xff989e99)
 var crop by remember(source){mutableStateOf(CropTransform())}
 var viewport by remember{mutableIntStateOf(1)}
 Dialog(onDismissRequest={if(!busy)onDismiss()},properties=DialogProperties(usePlatformDefaultWidth=false,dismissOnBackPress=!busy,dismissOnClickOutside=!busy)){
  Surface(Modifier.fillMaxWidth().padding(horizontal=24.dp),shape=RoundedCornerShape(28.dp),color=Color.White){
   Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)){
    Text("裁切显示范围",fontSize=20.sp,fontWeight=FontWeight.SemiBold,color=ink)
    Text("拖动调整位置，双指缩放",fontSize=13.sp,color=muted,modifier=Modifier.padding(top=6.dp,bottom=18.dp))
    Box(Modifier.widthIn(max=320.dp).fillMaxWidth().aspectRatio(1f).align(Alignment.CenterHorizontally).clipToBounds().background(Color(0xffe8eae7)).onSizeChanged{viewport=it.width}.pointerInput(source,viewport,busy){
     if(!busy)detectTransformGestures{centroid,pan,zoom,_->
      val unit=240f/viewport.coerceAtLeast(1)
      crop=ImageCrop.move(source.width,source.height,crop,zoom,pan.x*unit,pan.y*unit,(centroid.x-viewport/2f)*unit,(centroid.y-viewport/2f)*unit)
     }
    }){
     Image(source.asImageBitmap(),contentDescription="拖动和缩放裁切图片",contentScale=ContentScale.Crop,modifier=Modifier.fillMaxSize().graphicsLayer{scaleX=crop.zoom;scaleY=crop.zoom;translationX=crop.x/240f*viewport;translationY=crop.y/240f*viewport})
     Canvas(Modifier.matchParentSize()){
      val radius=size.minDimension/2
      val circle=Path().apply{addOval(androidx.compose.ui.geometry.Rect(Offset.Zero,size))}
      val outside=Path().apply{fillType=PathFillType.EvenOdd;addRect(androidx.compose.ui.geometry.Rect(Offset.Zero,size));addPath(circle)}
      drawPath(outside,Color.Black.copy(alpha=.5f))
      clipPath(circle){
       val inset=size.height*ScreenOrientation.FRAME_INSET/240
       val top=if(reversed)inset else 0f;val bottom=if(reversed)size.height else size.height-inset
       drawRect(Color.Black.copy(alpha=.4f),Offset(0f,if(reversed)0f else bottom),Size(size.width,inset))
       for(i in 1..2){val p=i/3f;drawLine(Color.White.copy(alpha=.35f),Offset(size.width*p,top),Offset(size.width*p,bottom),strokeWidth=1.dp.toPx());drawLine(Color.White.copy(alpha=.35f),Offset(0f,top+(bottom-top)*p),Offset(size.width,top+(bottom-top)*p),strokeWidth=1.dp.toPx())}
      }
      drawCircle(Color.White,radius-1.dp.toPx(),style=Stroke(2.dp.toPx()))
     }
    }
    Text("圆形范围为预览，${if(reversed)"顶部" else "底部"}阴影为边框及按键遮挡区域",fontSize=11.sp,color=muted,modifier=Modifier.padding(top=10.dp))
    Row(Modifier.fillMaxWidth().padding(top=8.dp),verticalAlignment=Alignment.CenterVertically){
     Text("缩放",fontSize=13.sp,color=ink)
     Slider(value=crop.zoom,onValueChange={crop=ImageCrop.move(source.width,source.height,crop,it/crop.zoom,0f,0f)},valueRange=1f..6f,enabled=!busy,modifier=Modifier.weight(1f).padding(horizontal=10.dp),colors=SliderDefaults.colors(thumbColor=ink,activeTrackColor=ink))
     TextButton(onClick={crop=CropTransform()},enabled=!busy){Text("重置",color=ink,fontSize=13.sp)}
    }
    if(error.isNotEmpty())Text(error,color=Color(0xffd65d58),fontSize=12.sp,modifier=Modifier.padding(bottom=8.dp))
    Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
     OutlinedButton(onClick=onDismiss,enabled=!busy,modifier=Modifier.weight(1f).height(48.dp)){Text("取消",color=ink)}
     Button(onClick={onConfirm(crop)},enabled=!busy,modifier=Modifier.weight(1f).height(48.dp),colors=ButtonDefaults.buttonColors(containerColor=ink,contentColor=Color.White)){Text(if(busy)"处理中…" else "确认裁切")}
    }
   }
  }
 }
}
