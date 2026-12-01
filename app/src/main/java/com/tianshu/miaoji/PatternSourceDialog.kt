package com.tianshu.miaoji

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable internal fun PatternSourceDialog(selected:String,onDismiss:()->Unit,onSelect:(String)->Unit){
 val ink=Color(0xff1c201d);val muted=Color(0xff989e99)
 Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
  Surface(Modifier.fillMaxWidth().padding(horizontal=24.dp),shape=RoundedCornerShape(28.dp),color=Color.White){
   Column(Modifier.padding(22.dp)){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
     Text("屏幕内容",fontSize=20.sp,fontWeight=FontWeight.SemiBold,color=ink,modifier=Modifier.weight(1f))
     IconButton(onClick=onDismiss,modifier=Modifier.size(32.dp)){Icon(Icons.Outlined.Close,"关闭",tint=muted,modifier=Modifier.size(20.dp))}
    }
    Spacer(Modifier.height(18.dp))
    listOf("todo","custom").forEach{mode->
     Row(Modifier.fillMaxWidth().padding(bottom=10.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xfff6f7f4)).clickable{onSelect(mode)}.padding(16.dp),verticalAlignment=Alignment.CenterVertically){
      Icon(if(mode=="todo")Icons.Outlined.EventNote else Icons.Outlined.Image,null,tint=ink,modifier=Modifier.size(24.dp))
      Column(Modifier.weight(1f).padding(horizontal=12.dp)){
       Text(if(mode=="todo")"待办事项界面" else "自定义界面",fontSize=16.sp,color=ink,fontWeight=FontWeight.Medium)
       Text(if(mode=="todo")"自动更新星期、待办和待查看会议" else "从相册选择图片设置到墨水屏",fontSize=12.sp,color=muted,modifier=Modifier.padding(top=5.dp))
      }
      Icon(if(selected==mode)Icons.Outlined.CheckCircle else Icons.Outlined.ChevronRight,null,tint=if(selected==mode)Color(0xff53b975) else muted,modifier=Modifier.size(20.dp))
     }
    }
   }
  }
 }
}
