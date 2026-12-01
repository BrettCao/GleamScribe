package com.tianshu.miaoji

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val AccountInk=Color(0xff1c201d)
private val AccountMuted=Color(0xff989e99)

@Composable private fun AccountAvatar(user:AccountUser?,size:androidx.compose.ui.unit.Dp){
 val context=LocalContext.current
 val seed=remember(user?.id,user?.avatarSeed){if(user==null)AvatarIdentity.guestSeed(context) else AvatarIdentity.accountSeed(user)}
 val palette=listOf(Color(0xff55a77b),Color(0xff6685b3),Color(0xffb67d82),Color(0xff9d86b6),Color(0xffbc965e))
 val color=palette[(seed and Long.MAX_VALUE).rem(palette.size).toInt()]
 val cells=remember(seed){val random=java.util.Random(seed);List(15){random.nextBoolean()}}
 Canvas(Modifier.size(size).clip(CircleShape).background(Color(0xffe9f0e9))){val unit=this.size.minDimension/7f;for(y in 0..4)for(x in 0..2)if(cells[y*3+x]||(y==2&&x==2)){drawRect(color,Offset((x+1)*unit,(y+1)*unit),Size(unit,unit));if(x!=2)drawRect(color,Offset((5-x)*unit,(y+1)*unit),Size(unit,unit))}}
}

@Composable internal fun DrawerUserHeader(user:AccountUser?,onOpen:()->Unit){
 Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick=onOpen).padding(top=8.dp,bottom=26.dp),verticalAlignment=Alignment.CenterVertically){
  AccountAvatar(user,54.dp)
  Column(Modifier.weight(1f).padding(start=14.dp)){Text(user?.username?:"未登录",fontSize=19.sp,fontWeight=FontWeight.SemiBold,color=AccountInk);Text(if(user==null)"登录 / 注册" else "个人中心",fontSize=12.sp,color=AccountMuted,modifier=Modifier.padding(top=5.dp))}
  Icon(Icons.Outlined.ChevronRight,contentDescription="登录或注册",tint=AccountMuted,modifier=Modifier.size(23.dp))
 }
}
@Composable internal fun DrawerFooterActions(onSettings:()->Unit,onFeedback:()->Unit){
 Row(Modifier.fillMaxWidth().padding(top=18.dp,bottom=16.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
  FilledTonalButton(onClick=onSettings,modifier=Modifier.weight(1f).height(50.dp),shape=RoundedCornerShape(16.dp),colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color(0xfff4f5f2),contentColor=AccountInk),contentPadding=PaddingValues(horizontal=10.dp)){Icon(Icons.Outlined.Settings,null,modifier=Modifier.size(20.dp));Text("设置",fontSize=15.sp,modifier=Modifier.padding(start=8.dp))}
  FilledTonalButton(onClick=onFeedback,modifier=Modifier.weight(1f).height(50.dp),shape=RoundedCornerShape(16.dp),colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color(0xfff4f5f2),contentColor=AccountInk),contentPadding=PaddingValues(horizontal=10.dp)){Icon(Icons.Outlined.ErrorOutline,null,modifier=Modifier.size(20.dp));Text("反馈",fontSize=15.sp,modifier=Modifier.padding(start=8.dp))}
 }
}
@Composable private fun AccountInput(title:String,value:String,onChange:(String)->Unit,secret:Boolean=false){
 var visible by remember{mutableStateOf(false)}
 Column(Modifier.fillMaxWidth().padding(vertical=13.dp)){
  Text(title,fontSize=14.sp,color=AccountInk,modifier=Modifier.padding(bottom=10.dp))
  TextField(
   value=value,onValueChange={val limit=if(secret)128 else 64;onChange(if(it.codePointCount(0,it.length)>limit)it.substring(0,it.offsetByCodePoints(0,limit)) else it)},singleLine=true,
   textStyle=TextStyle(color=AccountInk,fontSize=15.sp,lineHeight=22.sp),
   placeholder={Text("请输入"+title,color=AccountMuted,fontSize=15.sp,lineHeight=22.sp)},
   visualTransformation=if(secret&&!visible)PasswordVisualTransformation() else VisualTransformation.None,
   keyboardOptions=KeyboardOptions(autoCorrectEnabled=false,keyboardType=if(secret)KeyboardType.Password else KeyboardType.Text),
   trailingIcon=if(secret){{IconButton(onClick={visible=!visible},modifier=Modifier.size(40.dp)){Icon(if(visible)Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,contentDescription=if(visible)"隐藏密码" else "显示密码",tint=AccountMuted,modifier=Modifier.size(19.dp))}}}else null,
   modifier=Modifier.fillMaxWidth().heightIn(min=56.dp),shape=RoundedCornerShape(12.dp),
   colors=TextFieldDefaults.colors(
    focusedTextColor=AccountInk,unfocusedTextColor=AccountInk,cursorColor=AccountInk,
    focusedContainerColor=Color(0xfff1f3ef),unfocusedContainerColor=Color(0xfff8f9f7),
    focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,
    disabledIndicatorColor=Color.Transparent,errorIndicatorColor=Color.Transparent,
    focusedPlaceholderColor=AccountMuted,unfocusedPlaceholderColor=AccountMuted
   )
  )
 }
}
@Composable internal fun AccountPage(account:AccountClient,onSuccess:()->Unit){
 var register by remember{mutableStateOf(false)}
 var username by remember{mutableStateOf("")}
 var password by remember{mutableStateOf("")}
 var confirmation by remember{mutableStateOf("")}
 var error by remember{mutableStateOf("")}
 var busy by remember{mutableStateOf(false)}
 val scope=rememberCoroutineScope()
 Column(Modifier.fillMaxWidth().imePadding()){
  Text(if(register)"创建账号" else "欢迎回来",fontSize=27.sp,fontWeight=FontWeight.SemiBold,color=AccountInk,modifier=Modifier.padding(start=4.dp,top=12.dp))
  Text("使用用户名和密码"+if(register)"注册" else "登录",fontSize=14.sp,color=AccountMuted,modifier=Modifier.padding(start=4.dp,top=10.dp,bottom=26.dp))
  Row(Modifier.fillMaxWidth().background(Color(0xffeaece8),RoundedCornerShape(30.dp)).padding(4.dp)){
   listOf("登录","注册").forEachIndexed{index,label->val selected=register==(index==1);Box(Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(if(selected)Color.White else Color.Transparent).flatTab(selected=selected,onClick={register=index==1;password="";confirmation="";error=""}).padding(vertical=11.dp),contentAlignment=Alignment.Center){Text(label,color=if(selected)AccountInk else AccountMuted,fontSize=15.sp)}}
  }
  Column(Modifier.fillMaxWidth().padding(top=20.dp).background(Color.White,RoundedCornerShape(26.dp)).padding(horizontal=20.dp,vertical=8.dp)){
   AccountInput("用户名",username,{username=it;error=""})
   AccountInput("密码",password,{password=it;error=""},secret=true)
   if(register){AccountInput("确认密码",confirmation,{confirmation=it;error=""},secret=true)}
  }
  if(error.isNotEmpty())Text(error,color=Color(0xffd65d58),fontSize=13.sp,modifier=Modifier.padding(top=14.dp,start=6.dp))
  Button(onClick={if(register&&!AccountClient.validNewUsername(username)){error=AccountClient.USERNAME_HINT}else if(register&&!AccountClient.validNewPassword(password)){error=AccountClient.PASSWORD_HINT}else if(register&&password!=confirmation){error="两次输入的密码不一致"}else{busy=true;error="";val name=username;val secret=password;val creating=register;scope.launch{val result=withContext(Dispatchers.IO){runCatching{account.authenticate(name,secret,creating)}};busy=false;result.onSuccess{password="";confirmation="";onSuccess()}.onFailure{error=it.message?:"登录失败，请重试"}}}},enabled=!busy&&username.isNotBlank()&&password.isNotEmpty()&&(!register||confirmation.isNotEmpty()),modifier=Modifier.fillMaxWidth().padding(top=28.dp).height(50.dp),shape=RoundedCornerShape(50),colors=ButtonDefaults.buttonColors(containerColor=AccountInk,contentColor=Color.White)){Text(if(busy)"请稍候…" else if(register)"注册" else "登录",fontSize=15.sp)}
  Text(if(register)"用户名支持中文，2–64 个字符\n密码至少 6 位，包含字母和数字" else "使用已有用户名和密码登录",fontSize=12.sp,lineHeight=20.sp,color=AccountMuted,modifier=Modifier.align(Alignment.CenterHorizontally).padding(top=15.dp,bottom=24.dp))
 }
}
@Composable internal fun PersonalCenterPage(account:AccountClient,onLogin:()->Unit,onCloud:(Boolean)->Unit){
 val user=account.user
 val context=LocalContext.current
 val scope=rememberCoroutineScope()
 var genderPicker by remember{mutableStateOf(false)}
 var regionPicker by remember{mutableStateOf(false)}
 var deleting by remember{mutableStateOf(false)}
 var deletePassword by remember{mutableStateOf("")}
 var busy by remember{mutableStateOf(false)}
 var error by remember{mutableStateOf("")}
 val genderLabels=mapOf("" to "未设置","male" to "男","female" to "女","unspecified" to "不透露")
 LaunchedEffect(user?.id){if(user!=null){val result=withContext(Dispatchers.IO){runCatching{account.reload()}};result.onFailure{error=it.message?:"资料读取失败，请重试"}}}
 Column(Modifier.fillMaxWidth()){
  Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(26.dp)).padding(20.dp)){
   Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable{if(user==null)onLogin()}.padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
    AccountAvatar(user,76.dp)
    Text(user?.username?:"未登录",fontSize=23.sp,fontWeight=FontWeight.SemiBold,color=AccountInk,modifier=Modifier.padding(start=20.dp))
   }
   HorizontalDivider(color=Color(0xfff0f1ee),modifier=Modifier.padding(top=22.dp,bottom=12.dp))
   Row(Modifier.fillMaxWidth().padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.PersonOutline,null,tint=AccountInk,modifier=Modifier.size(21.dp));Text("用户名",color=AccountInk,fontSize=16.sp,modifier=Modifier.padding(start=13.dp).weight(1f));Text(user?.username?:"未登录",color=AccountMuted,fontSize=14.sp)}
  }
  Spacer(Modifier.height(26.dp))
  Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).padding(horizontal=20.dp)){
   ProfileSettingRow(Icons.Outlined.Cake,"生日",user?.birthday?.takeIf{it.isNotBlank()}?:"未设置",!busy){
    if(user==null)onLogin() else {
     val date=runCatching{LocalDate.parse(user.birthday)}.getOrElse{LocalDate.now().minusYears(25)}
     DatePickerDialog(context,{_,year,month,day->
      busy=true;error="";val birthday=LocalDate.of(year,month+1,day).toString()
      scope.launch{val result=withContext(Dispatchers.IO){runCatching{account.setBirthday(birthday)}};busy=false;result.onFailure{error=it.message?:"生日保存失败"}}
     },date.year,date.monthValue-1,date.dayOfMonth).apply{
      datePicker.minDate=Calendar.getInstance().apply{clear();set(1900,0,1)}.timeInMillis
      datePicker.maxDate=System.currentTimeMillis()
      setButton(android.content.DialogInterface.BUTTON_NEUTRAL,"清除"){_,_->busy=true;error="";scope.launch{val result=withContext(Dispatchers.IO){runCatching{account.setBirthday("")}};busy=false;result.onFailure{error=it.message?:"生日保存失败"}}}
     }.show()
    }
   }
   HorizontalDivider(color=Color(0xfff0f1ee))
   Row(Modifier.fillMaxWidth().clickable(enabled=!busy){if(user==null)onLogin() else genderPicker=true}.padding(vertical=22.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.Wc,null,tint=AccountInk,modifier=Modifier.size(22.dp));Text("性别",color=AccountInk,fontSize=17.sp,modifier=Modifier.padding(start=13.dp).weight(1f));Text(genderLabels[user?.gender]?:"未设置",color=AccountMuted,fontSize=14.sp);Icon(Icons.Outlined.ChevronRight,null,tint=AccountMuted,modifier=Modifier.padding(start=8.dp).size(22.dp))}
   HorizontalDivider(color=Color(0xfff0f1ee))
   ProfileSettingRow(Icons.Outlined.Public,"地区",user?.region?.takeIf{it.isNotBlank()}?:"未设置",!busy){if(user==null)onLogin() else regionPicker=true}
  }
  Spacer(Modifier.height(26.dp))
  if(user!=null){Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(26.dp)).padding(horizontal=20.dp)){
   Text("Agent 配置云端备份",color=AccountInk,fontSize=17.sp,modifier=Modifier.padding(top=20.dp,bottom=10.dp))
   Text("仅在你确认后传输配置和 API Key",color=AccountMuted,fontSize=12.sp)
   Row(Modifier.fillMaxWidth().padding(vertical=16.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){OutlinedButton(onClick={onCloud(true)},modifier=Modifier.weight(1f)){Text("上传配置",color=AccountInk)};OutlinedButton(onClick={onCloud(false)},modifier=Modifier.weight(1f)){Text("恢复配置",color=AccountInk)}}
  };Spacer(Modifier.height(26.dp))}
  Row(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).clickable(enabled=user!=null&&!busy){deleting=true;deletePassword="";error=""}.padding(horizontal=20.dp,vertical=23.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Outlined.PersonRemove,null,tint=AccountMuted,modifier=Modifier.size(22.dp));Text("注销账号",fontSize=17.sp,color=if(user==null)AccountMuted else Color(0xffd65d58),modifier=Modifier.padding(start=13.dp).weight(1f));if(user==null)Text("请先登录",fontSize=13.sp,color=AccountMuted)}
  if(error.isNotEmpty())Text(error,color=Color(0xffd65d58),fontSize=13.sp,modifier=Modifier.padding(14.dp))
 }
 if(regionPicker)ProfileRegionPicker(user?.region.orEmpty(),busy,error,onDismiss={regionPicker=false;error=""},onSelect={region->busy=true;error="";scope.launch{val result=withContext(Dispatchers.IO){runCatching{account.setRegion(region)}};busy=false;result.onSuccess{regionPicker=false}.onFailure{error=it.message?:"地区保存失败"}}})
 if(genderPicker)AlertDialog(onDismissRequest={if(!busy)genderPicker=false},title={Text("性别")},text={Column{genderLabels.filterKeys{it.isNotEmpty()}.forEach{(value,label)->Row(Modifier.fillMaxWidth().clickable(enabled=!busy){busy=true;scope.launch{val result=withContext(Dispatchers.IO){runCatching{account.setGender(value)}};busy=false;result.onSuccess{genderPicker=false}.onFailure{error=it.message?:"保存失败";genderPicker=false}}}.padding(vertical=15.dp),verticalAlignment=Alignment.CenterVertically){Text(label,modifier=Modifier.weight(1f));RadioButton(selected=user?.gender==value,onClick=null)}}}},confirmButton={TextButton(onClick={genderPicker=false},enabled=!busy){Text("取消")}})
 if(deleting)AlertDialog(onDismissRequest={if(!busy)deleting=false},title={Text("注销账号")},text={Column{Text("删除账号及其云端配置，无法恢复。本机录音和闪念保留。",fontSize=14.sp);AccountInput("密码",deletePassword,{deletePassword=it},secret=true);if(error.isNotEmpty())Text(error,color=Color(0xffd65d58),fontSize=12.sp)}},confirmButton={TextButton(enabled=!busy&&deletePassword.isNotEmpty(),onClick={busy=true;val password=deletePassword;scope.launch{val result=withContext(Dispatchers.IO){runCatching{account.deleteAccount(password)}};busy=false;result.onSuccess{deletePassword="";deleting=false;error=""}.onFailure{error=it.message?:"注销失败"}}}){Text(if(busy)"请稍候…" else "确认注销",color=Color(0xffd65d58))}},dismissButton={TextButton(onClick={deleting=false;deletePassword="";error=""},enabled=!busy){Text("取消")}})
}
@Composable private fun ProfileSettingRow(icon:androidx.compose.ui.graphics.vector.ImageVector,title:String,value:String,enabled:Boolean,onClick:()->Unit){
 Row(Modifier.fillMaxWidth().clickable(enabled=enabled,onClick=onClick).padding(vertical=22.dp),verticalAlignment=Alignment.CenterVertically){Icon(icon,null,tint=AccountInk,modifier=Modifier.size(22.dp));Text(title,color=AccountInk,fontSize=17.sp,modifier=Modifier.padding(start=13.dp).weight(1f));Text(value,color=AccountMuted,fontSize=14.sp,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,modifier=Modifier.widthIn(max=180.dp));Icon(Icons.Outlined.ChevronRight,null,tint=AccountMuted,modifier=Modifier.padding(start=8.dp).size(22.dp))}
}
@Composable private fun ProfileRegionPicker(selected:String,busy:Boolean,error:String,onDismiss:()->Unit,onSelect:(String)->Unit){
 var search by remember{mutableStateOf("")}
 val regions=remember{val common=listOf("中国大陆","中国香港","中国澳门","中国台湾");common+Locale.getISOCountries().filter{it !in setOf("CN","HK","MO","TW")}.map{Locale("",it).getDisplayCountry(Locale.SIMPLIFIED_CHINESE)}.distinct().sortedWith(java.text.Collator.getInstance(Locale.SIMPLIFIED_CHINESE))}
 Dialog(onDismissRequest={if(!busy)onDismiss()},properties=DialogProperties(usePlatformDefaultWidth=false)){
  Surface(color=Color(0xfff6f6f6),modifier=Modifier.fillMaxSize()){
   Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()){
    Box(Modifier.fillMaxWidth().height(64.dp),contentAlignment=Alignment.Center){IconButton(onClick=onDismiss,enabled=!busy,modifier=Modifier.align(Alignment.CenterStart).padding(start=12.dp)){Icon(Icons.Outlined.ChevronLeft,"返回",tint=AccountInk)};Text("地区",fontSize=20.sp,fontWeight=FontWeight.SemiBold,color=AccountInk)}
    OutlinedTextField(value=search,onValueChange={search=it.take(100)},singleLine=true,placeholder={Text("搜索国家或地区",color=AccountMuted)},leadingIcon={Icon(Icons.Outlined.Search,null,tint=AccountMuted)},shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=12.dp))
    if(error.isNotBlank())Text(error,color=Color(0xffd65d58),fontSize=13.sp,modifier=Modifier.padding(horizontal=24.dp,vertical=8.dp))
    LazyColumn(Modifier.weight(1f).padding(horizontal=22.dp).clip(RoundedCornerShape(26.dp)).background(Color.White),contentPadding=PaddingValues(horizontal=20.dp,vertical=10.dp)){
     val visible=(listOf("")+regions).filter{it.isEmpty()&&search.isEmpty()||it.contains(search,ignoreCase=true)&&it.isNotEmpty()}
     if(visible.isEmpty())item{Text("未找到匹配的地区",color=AccountMuted,modifier=Modifier.padding(vertical=24.dp))}
     items(visible,key={it}){region->Row(Modifier.fillMaxWidth().flatTab(selected=selected==region,onClick={if(!busy)onSelect(region)}).padding(vertical=21.dp),verticalAlignment=Alignment.CenterVertically){Text(region.ifEmpty{"未设置"},fontSize=17.sp,color=AccountInk,modifier=Modifier.weight(1f));Box(Modifier.size(23.dp).background(if(region==selected)Color.Black else Color.Transparent,CircleShape).border(1.dp,if(region==selected)Color.Black else Color(0xffd4d7d2),CircleShape),contentAlignment=Alignment.Center){if(region==selected)Icon(Icons.Outlined.Check,null,tint=Color.White,modifier=Modifier.size(16.dp))}}}
    }
    Spacer(Modifier.height(18.dp))
   }
  }
 }
}
@Composable internal fun PersonalCenterAction(account:AccountClient,onLogin:()->Unit,onError:(String)->Unit){
 val scope=rememberCoroutineScope();var busy by remember{mutableStateOf(false)}
 Button(onClick={if(account.user==null)onLogin() else {busy=true;scope.launch{val result=withContext(Dispatchers.IO){runCatching{account.logout()}};busy=false;result.onFailure{onError(it.message?:"退出失败，请重试")}}}},enabled=!busy,modifier=Modifier.fillMaxWidth().padding(horizontal=22.dp,vertical=20.dp).height(50.dp),shape=RoundedCornerShape(50),colors=ButtonDefaults.buttonColors(containerColor=if(account.user==null)AccountInk else Color(0xfff9eeeb),contentColor=if(account.user==null)Color.White else Color(0xffd65d58))){Text(if(busy)"请稍候…" else if(account.user==null)"登录 / 注册" else "退出登录",fontSize=15.sp)}
}
