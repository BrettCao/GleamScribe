package com.tianshu.miaoji

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

// Keep platform defaults from introducing purple accents into the approved palette.
@Composable internal fun ShiguangTheme(content:@Composable ()->Unit){
 MaterialTheme(colorScheme=lightColorScheme(
  primary=Color(0xff1c201d),onPrimary=Color.White,primaryContainer=Color(0xffedf0ea),onPrimaryContainer=Color(0xff1c201d),
  secondary=Color(0xff555d55),onSecondary=Color.White,secondaryContainer=Color(0xffedf0ea),onSecondaryContainer=Color(0xff1c201d),
  tertiary=Color(0xff555d55),onTertiary=Color.White,tertiaryContainer=Color(0xffedf0ea),onTertiaryContainer=Color(0xff1c201d),
  background=Color(0xfff5f5f4),onBackground=Color(0xff1c201d),surface=Color.White,onSurface=Color(0xff1c201d),
  surfaceVariant=Color(0xfff8f9f7),onSurfaceVariant=Color(0xff989e99),surfaceTint=Color.Transparent,
  surfaceContainerLowest=Color.White,surfaceContainerLow=Color.White,surfaceContainer=Color.White,surfaceContainerHigh=Color.White,surfaceContainerHighest=Color(0xfff5f5f4),
  outline=Color(0xffe0e4de),outlineVariant=Color(0xffeff0ed),error=Color(0xffd65d58),onError=Color.White
 ),content=content)
}

// Tabs respond with a small motion instead of painting a rectangular ripple panel.
@Composable internal fun Modifier.flatTab(selected:Boolean,onClick:()->Unit):Modifier{
 val source=remember{MutableInteractionSource()}
 val pressed by source.collectIsPressedAsState()
 val factor by animateFloatAsState(if(pressed).95f else 1f,animationSpec=tween(120),label="导航按压")
 return this.scale(factor).selectable(selected=selected,interactionSource=source,indication=null,role=Role.Tab,onClick=onClick)
}

@Composable internal fun AgentSelectionControl(selected:Boolean,onClick:()->Unit){
 val source=remember{MutableInteractionSource()}
 Box(Modifier.size(48.dp).selectable(selected=selected,interactionSource=source,indication=null,role=Role.RadioButton,onClick=onClick),contentAlignment=Alignment.Center){
  Box(Modifier.size(18.dp).background(Color.White,CircleShape).border(1.dp,Color(0xffd1d7d2),CircleShape),contentAlignment=Alignment.Center){if(selected)Box(Modifier.size(12.dp).background(Color(0xff55be77),CircleShape))}
 }
}

// The glyph is anchored at the slot's lower right. Center the feedback on that
// glyph instead of using the default ripple centered on the larger touch target.
@Composable internal fun DeviceSettingsButton(modifier:Modifier=Modifier,onClick:()->Unit){
 val source=remember{MutableInteractionSource()}
 val lightHaptic=rememberLightHaptic()
 LaunchedEffect(source,lightHaptic){source.interactions.collect{if(it is PressInteraction.Press)lightHaptic()}}
 val pressed by source.collectIsPressedAsState()
 val feedback by animateColorAsState(if(pressed)Color(0xffe9ece8) else Color.Transparent,animationSpec=tween(100),label="设备设置按压")
 Box(modifier.size(48.dp).clickable(interactionSource=source,indication=null,role=Role.Button,onClick=onClick)){
  Box(Modifier.align(Alignment.BottomEnd).offset(5.dp,5.dp).size(32.dp).background(feedback,CircleShape),contentAlignment=Alignment.Center){
   Icon(Icons.Outlined.Settings,contentDescription="录音设置",tint=Color(0xff989e99),modifier=Modifier.size(22.dp))
  }
 }
}

// Short keyboard-tap feedback follows the user's touch-feedback setting and is
// supported on phones that ignore the lighter CLOCK_TICK effect.
// Use it only from direct user interactions, never from restored device state.
@Composable internal fun rememberLightHaptic():()->Unit{
 val view=LocalView.current
 return remember(view){{view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);Unit}}
}

// Same 24-unit outline as the approved preview's device navigation symbol.
@Composable internal fun MicDeviceIcon(selected:Boolean=false,tint:Color=Color(0xff989e99),description:String?=null){
 Canvas(Modifier.size(24.dp).semantics{if(description!=null)contentDescription=description}){
  val unit=size.minDimension/24f
  val origin=Offset(5*unit,3*unit)
  val body=Size(14*unit,18*unit)
  val radius=CornerRadius(7*unit)
  if(selected)drawRoundRect(Color(0xffb7dfc1),origin,body,radius)
  drawRoundRect(tint,origin,body,radius,style=Stroke(1.8f*unit))
  drawCircle(tint,3*unit,Offset(12*unit,11*unit),style=Stroke(1.8f*unit))
 }
}
