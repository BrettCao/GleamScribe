package com.tianshu.miaoji

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

internal val agentCapabilities=listOf("文本模型","图像理解","视频理解","图像生成","向量","语音识别","语音合成")
internal val agentProtocols=linkedMapOf("chat_completions" to "Chat Completions","responses" to "Responses","anthropic_messages" to "Anthropic Messages")
private val EditorInk=Color(0xff1c201d)
private val EditorMuted=Color(0xff989e99)
private val EditorLine=Color(0xffeff0ed)
internal fun agentLastUsed(time:Long)=if(time<=0)"从未使用" else SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.getDefault()).format(Date(time))

internal data class AgentModelDraft(val key:String=UUID.randomUUID().toString(),val id:String="",val capabilities:List<String> = listOf("文本模型"),val context:String="",val output:String="")
internal class AgentEditorDraft(val original:AgentConfig?){
 val id=original?.id
 var name by mutableStateOf(original?.name.orEmpty())
 var type by mutableStateOf(original?.type?:"codex")
 var apiKey by mutableStateOf(original?.apiKey.orEmpty())
 var base by mutableStateOf(original?.apiBase.orEmpty())
 var protocol by mutableStateOf(original?.protocol?:"responses")
 var selectedModel by mutableStateOf(original?.model.orEmpty())
 val models=mutableStateListOf<AgentModelDraft>().apply{
  original?.models?.forEach{add(AgentModelDraft(id=it.id,capabilities=it.capabilities,context=it.contextWindow?.toString().orEmpty(),output=it.maxOutput?.toString().orEmpty()))}
  if(isEmpty()&&!original?.model.isNullOrBlank())add(AgentModelDraft(id=original!!.model))
 }
 fun toConfig():AgentConfig{
  require(name.trim().length in 1..100){"请输入配置名称（最多 100 字）"}
  val api=type !in setOf("codex","claude")
  if(api){require(apiKey.isNotBlank()){ "请输入 API Key" };val uri=runCatching{java.net.URI(base.trim())}.getOrNull();require(uri!=null&&uri.scheme=="https"&&!uri.host.isNullOrBlank()&&uri.userInfo==null&&uri.query==null&&uri.fragment==null){"请输入有效的 HTTPS API Base"}}
  require(protocol in agentProtocols){"请选择支持的协议"}
  val parsed=if(api)models.map{m->require(m.id.trim().length in 1..200){"请填写模型名称或 ID"};fun number(value:String):Long?{if(value.isBlank())return null;return value.toLongOrNull()?.takeIf{it in 1..Int.MAX_VALUE.toLong()}?:throw IllegalArgumentException("上下文窗口和最大输出须为正整数")};AgentModel(m.id.trim(),m.capabilities,number(m.context),number(m.output))}else emptyList()
  require(parsed.map{it.id}.distinct().size==parsed.size){"模型名称不能重复"}
  val selected=parsed.firstOrNull{it.id==selectedModel.trim()}?.id?:parsed.firstOrNull{ "文本模型" in it.capabilities }?.id.orEmpty()
  return AgentConfig(id=id?:UUID.randomUUID().toString(),name=name.trim(),type=type,apiKey=if(api)apiKey.trim() else "",apiBase=if(api)base.trim() else "",protocol=protocol,model=selected,models=parsed,lastUsed=original?.lastUsed?:0)
 }
}

@Composable private fun EditorField(title:String,content:@Composable ColumnScope.()->Unit){
 Column(Modifier.fillMaxWidth().padding(vertical=17.dp)){
  Text(title,color=EditorInk,fontSize=14.sp,modifier=Modifier.padding(bottom=10.dp))
  content()
 }
}
@Composable private fun EditorInput(value:String,onChange:(String)->Unit,hint:String,modifier:Modifier=Modifier,secret:Boolean=false,numeric:Boolean=false,trailing:(@Composable ()->Unit)?=null){
 BasicTextField(value=value,onValueChange=onChange,singleLine=true,textStyle=TextStyle(color=EditorInk,fontSize=15.sp),cursorBrush=SolidColor(EditorInk),visualTransformation=if(secret)PasswordVisualTransformation() else VisualTransformation.None,keyboardOptions=KeyboardOptions(keyboardType=if(numeric)KeyboardType.Number else if(secret)KeyboardType.Password else KeyboardType.Text),modifier=modifier.fillMaxWidth().background(Color(0xfff8f9f7),RoundedCornerShape(12.dp)).border(1.dp,Color(0xffe7eae5),RoundedCornerShape(12.dp)).padding(horizontal=12.dp,vertical=13.dp),decorationBox={inner->Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.weight(1f)){if(value.isEmpty())Text(hint,color=EditorMuted,fontSize=14.sp);inner()};trailing?.invoke()}})
}
@Composable private fun EditorChoice(value:String,onClick:()->Unit){
 Row(Modifier.fillMaxWidth().background(Color(0xfff8f9f7),RoundedCornerShape(12.dp)).border(1.dp,Color(0xffe7eae5),RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).clickable(onClick=onClick).padding(horizontal=12.dp,vertical=13.dp),verticalAlignment=Alignment.CenterVertically){Text(value,Modifier.weight(1f),fontSize=15.sp,color=EditorInk);Icon(Icons.Outlined.ChevronRight,null,tint=EditorMuted,modifier=Modifier.size(18.dp))}
}
@Composable internal fun AgentChoiceList(options:Map<String,String>,selected:String,onSelect:(String)->Unit){
 Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp)).padding(horizontal=18.dp,vertical=7.dp)){
  options.forEach{(value,label)->Row(Modifier.fillMaxWidth().selectable(selected=selected==value,role=androidx.compose.ui.semantics.Role.RadioButton){onSelect(value)}.padding(vertical=21.dp),verticalAlignment=Alignment.CenterVertically){Text(label,Modifier.weight(1f),color=EditorInk,fontSize=17.sp);Box(Modifier.size(23.dp).background(if(selected==value)Color.Black else Color.Transparent,CircleShape).border(1.dp,if(selected==value)Color.Black else Color(0xffd4d7d2),CircleShape),contentAlignment=Alignment.Center){if(selected==value)Icon(Icons.Outlined.Check,null,tint=Color.White,modifier=Modifier.size(16.dp))}}}
 }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun AgentEditorContent(draft:AgentEditorDraft,typeLabels:Map<String,String>,selected:Boolean,connected:Boolean,authBusy:Boolean,error:String,onChoose:(String)->Unit,onAuth:()->Unit,onSave:()->Unit,onDelete:()->Unit,accountLabel:String=""){
 var showKey by remember(draft){mutableStateOf(false)}
 var expanded by remember(draft){mutableStateOf(false)}
 Column(Modifier.fillMaxWidth().imePadding()){
  Column(Modifier.fillMaxWidth().background(Color.White,RoundedCornerShape(26.dp)).padding(horizontal=20.dp,vertical=7.dp)){
   EditorField("配置名称"){EditorInput(draft.name,{draft.name=it.take(100)},"输入配置名称")};HorizontalDivider(color=EditorLine)
   EditorField("配置类型"){EditorChoice(typeLabels[draft.type]?:"Claude（已停用）"){onChoose("配置类型")}}
   if(draft.type=="codex"){
    HorizontalDivider(color=EditorLine)
    EditorField("账号授权"){
     Text(if(authBusy)"正在等待浏览器授权…" else if(connected)"已授权" else "未授权",color=EditorMuted,fontSize=14.sp)
     if(accountLabel.isNotBlank())Text(accountLabel,fontSize=13.sp,color=EditorMuted,modifier=Modifier.padding(top=7.dp))
     OutlinedButton(onClick=onAuth,enabled=draft.id!=null&&(!authBusy||!connected),modifier=Modifier.fillMaxWidth().padding(top=12.dp).height(46.dp),colors=ButtonDefaults.outlinedButtonColors(contentColor=EditorInk)){Text(if(authBusy&&!connected)"取消本次授权" else if(authBusy)"正在断开…" else if(connected)"断开授权" else "Continue with ChatGPT")}
     if(authBusy&&!connected)Text("请在浏览器完成登录，再点击“返回拾光随记”。",fontSize=12.sp,color=EditorMuted,modifier=Modifier.padding(top=8.dp))
     if(draft.id==null)Text("保存配置后即可登录授权",fontSize=12.sp,color=EditorMuted,modifier=Modifier.padding(top=5.dp))
    }
   }else if(draft.type=="claude"){Text("此配置类型已停用，请选择其他配置类型。",color=EditorMuted,fontSize=13.sp)}else{
    if(draft.type=="custom"){HorizontalDivider(color=EditorLine);EditorField("协议"){EditorChoice(agentProtocols[draft.protocol]?:draft.protocol){onChoose("协议")}}}
    HorizontalDivider(color=EditorLine)
    EditorField("API Key"){EditorInput(draft.apiKey,{draft.apiKey=it},"输入 API Key",secret=!showKey,trailing={Text(if(showKey)"隐藏" else "显示",color=EditorMuted,fontSize=12.sp,modifier=Modifier.clickable{showKey=!showKey}.padding(start=10.dp))})}
    HorizontalDivider(color=EditorLine)
    EditorField("API Base"){EditorInput(draft.base,{draft.base=it},if(draft.type=="deepseek")"例如：https://api.deepseek.com/v1" else "https://…");Text("填写服务提供方的 API 地址",fontSize=12.sp,color=EditorMuted,modifier=Modifier.padding(top=8.dp))}
    HorizontalDivider(color=EditorLine)
    Row(Modifier.fillMaxWidth().clickable{expanded=!expanded}.padding(vertical=18.dp),verticalAlignment=Alignment.CenterVertically){Text("模型列表",fontSize=14.sp,color=EditorInk);Text("（高级 · 可选）",fontSize=12.sp,color=EditorMuted,modifier=Modifier.weight(1f));Icon(if(expanded)Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,null,tint=EditorMuted,modifier=Modifier.size(20.dp))}
    if(expanded){
     if(draft.models.isEmpty())Text("暂无模型，可按需添加",fontSize=13.sp,color=EditorMuted,modifier=Modifier.padding(vertical=12.dp))
     draft.models.forEachIndexed{index,model->key(model.key){
      Column(Modifier.padding(bottom=12.dp).fillMaxWidth().background(Color(0xfff8f9f7),RoundedCornerShape(16.dp)).padding(12.dp)){
       Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.weight(1f)){EditorInput(model.id,{name->draft.models[index]=model.copy(id=name);if(draft.selectedModel==model.id)draft.selectedModel=name},"模型名称或 ID")};IconButton(onClick={draft.models.removeAt(index);if(draft.selectedModel==model.id)draft.selectedModel=""},modifier=Modifier.size(36.dp)){Icon(Icons.Outlined.DeleteOutline,"删除此模型",tint=EditorMuted,modifier=Modifier.size(19.dp))}}
       FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.padding(top=12.dp)){
        agentCapabilities.forEach{cap->val checked=cap in model.capabilities;Text(cap,fontSize=11.sp,color=if(checked)Color(0xff438858) else EditorMuted,modifier=Modifier.background(if(checked)Color(0xffe6f3e8) else Color(0xffeff0ed),RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp)).clickable{draft.models[index]=model.copy(capabilities=if(checked)model.capabilities-cap else model.capabilities+cap)}.padding(horizontal=7.dp,vertical=5.dp))}
       }
       Row(Modifier.padding(top=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Column(Modifier.weight(1f)){Text("上下文窗口",fontSize=11.sp,color=EditorMuted,modifier=Modifier.padding(bottom=5.dp));EditorInput(model.context,{draft.models[index]=model.copy(context=it)},"可选",numeric=true)}
        Column(Modifier.weight(1f)){Text("最大输出",fontSize=11.sp,color=EditorMuted,modifier=Modifier.padding(bottom=5.dp));EditorInput(model.output,{draft.models[index]=model.copy(output=it)},"可选",numeric=true)}
       }
       Row(Modifier.fillMaxWidth().clickable{draft.selectedModel=model.id}.padding(top=12.dp),verticalAlignment=Alignment.CenterVertically){RadioButton(selected=draft.selectedModel==model.id&&model.id.isNotBlank(),onClick={draft.selectedModel=model.id},modifier=Modifier.size(28.dp),colors=RadioButtonDefaults.colors(selectedColor=EditorInk,unselectedColor=Color(0xffcdd2cb)));Text("用于内容分析",fontSize=12.sp,color=EditorMuted,modifier=Modifier.padding(start=6.dp))}
      }
     }}
     OutlinedButton(enabled=draft.models.size<50,onClick={draft.models.add(AgentModelDraft())},modifier=Modifier.fillMaxWidth(),colors=ButtonDefaults.outlinedButtonColors(contentColor=EditorInk)){Icon(Icons.Outlined.Add,null,modifier=Modifier.size(18.dp));Text("添加模型",modifier=Modifier.padding(start=6.dp))}
     Text("可为每个模型配置能力、上下文窗口和最大输出",fontSize=11.sp,color=EditorMuted,modifier=Modifier.padding(top=8.dp,bottom=17.dp))
    }
   }
   HorizontalDivider(color=EditorLine)
   EditorField("上次使用时间"){Text(agentLastUsed(draft.original?.lastUsed?:0),fontSize=13.sp,color=EditorMuted)}
  }
  if(error.isNotBlank())Text(error,color=Color(0xffd65d58),fontSize=13.sp,modifier=Modifier.padding(top=14.dp,start=8.dp))
  Button(onClick=onSave,enabled=!authBusy,modifier=Modifier.fillMaxWidth().padding(top=30.dp).height(50.dp),shape=RoundedCornerShape(50),colors=ButtonDefaults.buttonColors(containerColor=EditorInk,contentColor=Color.White)){Text("保存",fontSize=15.sp)}
  if(draft.id!=null){Button(onClick=onDelete,enabled=!selected&&!authBusy,modifier=Modifier.fillMaxWidth().padding(top=12.dp).height(50.dp),shape=RoundedCornerShape(50),colors=ButtonDefaults.buttonColors(containerColor=Color(0xfffaeeee),contentColor=Color(0xffdc685f),disabledContainerColor=Color(0xfff0f1ee),disabledContentColor=Color(0xffb7bdb6))){Text("删除配置",fontSize=15.sp)};if(selected)Text("当前使用中的配置不可删除",fontSize=12.sp,color=EditorMuted,modifier=Modifier.align(Alignment.CenterHorizontally).padding(top=10.dp))}
  Spacer(Modifier.height(24.dp))
 }
}
