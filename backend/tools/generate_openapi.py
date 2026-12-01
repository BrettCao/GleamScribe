"""Generate the checked-in OpenAPI document; not needed to run the Go service."""
import json
from pathlib import Path

ref=lambda name:{"$ref":"#/components/schemas/"+name}
obj=lambda properties,required=():{"type":"object","properties":properties,"required":list(required),"additionalProperties":False}
string={"type":"string"}
integer={"type":"integer","format":"int64"}
schemas={
 "User":obj({"id":string,"username":string,"gender":{"type":"string","enum":["","male","female","unspecified"]},"createdAt":integer},["id","username","gender","createdAt"]),
 "Credentials":obj({"username":{"type":"string","minLength":2,"maxLength":64,"description":"支持中文用户名，长度按 Unicode 字符计数。"},"password":{"type":"string","format":"password","maxLength":128}},["username","password"]),
 "Tokens":obj({"accessToken":string,"refreshToken":string,"tokenType":{"type":"string","const":"Bearer"},"expiresIn":integer,"user":ref("User")},["accessToken","refreshToken","tokenType","expiresIn","user"]),
 "Refresh":obj({"refreshToken":string},["refreshToken"]),
 "PasswordChange":obj({"currentPassword":{"type":"string","format":"password"},"newPassword":{"type":"string","format":"password","minLength":8,"maxLength":128}},["currentPassword","newPassword"]),
 "PasswordConfirmation":obj({"password":{"type":"string","format":"password"}},["password"]),
 "GenderUpdate":obj({"gender":{"type":"string","enum":["","male","female","unspecified"]}},["gender"]),
 "ConfigUpdate":obj({"data":{"type":"object","additionalProperties":True}},["data"]),
 "ConfigDocument":obj({"revision":integer,"updatedAt":integer,"data":{"type":"object","additionalProperties":True}},["revision","updatedAt","data"]),
 "Task":obj({"id":string,"agentId":string,"clientReference":string,"status":{"type":"string","enum":["pending","running","succeeded","failed","cancelled"]},"createdAt":integer,"updatedAt":integer,"result":{},"failure":string},["id","agentId","status","createdAt","updatedAt"]),
 "TaskCreate":obj({"agentId":{"type":"string","maxLength":100},"clientReference":{"type":"string","maxLength":200},"input":{},"consentToCloud":{"type":"boolean","const":True}},["agentId","input","consentToCloud"]),
 "TaskCreated":obj({"task":ref("Task"),"callbackUrl":{"type":"string","format":"uri"},"callbackSecret":string},["task","callbackUrl","callbackSecret"]),
 "TaskEvent":obj({"status":{"type":"string","enum":["running","succeeded","failed"]},"result":{},"failure":{"type":"string","maxLength":2000}},["status"]),
 "CallbackAccepted":obj({"accepted":{"type":"boolean"},"duplicate":{"type":"boolean"}},["accepted","duplicate"]),
 "OAuthStart":obj({"agentId":{"type":"string","maxLength":100}},["agentId"]),
 "OAuthStarted":obj({"flowId":string,"authorizationUrl":{"type":"string","format":"uri"},"expiresIn":integer},["flowId","authorizationUrl","expiresIn"]),
 "OAuthStatus":obj({"status":{"type":"string","enum":["pending","processing","succeeded","failed","expired"]}},["status"]),
 "Connection":obj({"id":string,"provider":string,"agentId":string,"expiresAt":integer,"updatedAt":integer},["id","provider","agentId","expiresAt","updatedAt"]),
 "SpeechUpload":obj({"size":{"type":"integer","minimum":1,"maximum":200*1024*1024},"format":{"type":"string","enum":["ogg","wav"]},"md5":string,"useCustomVolcKey":{"type":"boolean","description":"后续识别请求会提供个人火山语音 API Key。"}},["size","format","md5"]),
 "SpeechUploadTicket":obj({"id":string,"uploadUrl":{"type":"string","format":"uri"},"downloadUrl":{"type":"string","format":"uri"},"deleteToken":string,"expiresAt":integer,"headers":{"type":"object","additionalProperties":string}},["id","uploadUrl","downloadUrl","deleteToken","expiresAt","headers"]),
 "SpeechRecognize":obj({"channels":{"type":"integer","minimum":1,"maximum":2},"durationMs":{"type":"integer","minimum":1,"maximum":18000000},"volcApiKey":{"type":"string","format":"password","writeOnly":True,"maxLength":512,"description":"可选的个人语音 API Key。缺省时使用后端默认 Key。"}},["channels","durationMs"]),
 "SpeechTaskStatus":obj({"status":{"type":"string","enum":["queued","submitting","processing","done","failed","cancelled"]}},["status"]),
 "SpeechTask":obj({"status":{"type":"string","enum":["queued","submitting","processing","done","failed","cancelled"]},"code":string,"updatedAt":integer,"response":{"type":"object","additionalProperties":True}},["status","code","updatedAt"]),
 "Error":obj({"error":obj({"code":string,"message":string},["code","message"]),"requestId":string},["error","requestId"]),
}
paths={}
def operation(method,path,summary,response=None,body=None,status=200,public=False,parameters=(),description=None):
 op={"summary":summary,"responses":{str(status):{"description":"成功"},"default":{"description":"接口错误，详见 API.md","content":{"application/json":{"schema":ref("Error")}}}}}
 if response:op['responses'][str(status)]['content']={"application/json":{"schema":ref(response) if isinstance(response,str) else response}}
 if body:op['requestBody']={"required":True,"content":{"application/json":{"schema":ref(body)}}}
 if public:op['security']=[]
 if parameters:op['parameters']=list(parameters)
 if description:op['description']=description
 paths.setdefault(path,{})[method]=op

prefix='/api/v1'
operation('post',prefix+'/auth/register','用户名密码注册','Tokens','Credentials',201,True)
operation('post',prefix+'/auth/login','用户名密码登录','Tokens','Credentials',public=True)
operation('post',prefix+'/auth/refresh','刷新并轮换会话令牌','Tokens','Refresh',public=True)
operation('post',prefix+'/auth/logout','退出当前会话',status=204)
operation('post',prefix+'/auth/password','修改密码并撤销全部会话',body='PasswordChange',status=204)
operation('get',prefix+'/users/me','当前用户，仅有性别资料','User')
operation('patch',prefix+'/users/me','修改性别','User','GenderUpdate')
operation('delete',prefix+'/users/me','注销账号及其服务端数据',body='PasswordConfirmation',status=204)
operation('get',prefix+'/users/me/config','读取用户配置和版本','ConfigDocument')
operation('put',prefix+'/users/me/config','按版本保存配置','ConfigDocument','ConfigUpdate',parameters=[{"name":"If-Match","in":"header","required":True,"schema":string,"description":"读取配置返回的 ETag，例如双引号包围的 0；版本冲突返回 409"}])
operation('post',prefix+'/agent/tasks','登记异步任务，不自动执行模型','TaskCreated','TaskCreate',201)
operation('get',prefix+'/agent/tasks','查询当前用户最近 100 个任务',obj({"items":{"type":"array","items":ref('Task')}},['items']))
task_id={"name":"id","in":"path","required":True,"schema":string}
operation('get',prefix+'/agent/tasks/{id}','读取任务结果','Task',parameters=[task_id])
operation('post',prefix+'/agent/tasks/{id}/cancel','取消尚未结束的任务',status=204,parameters=[task_id])
operation('post','/callbacks/agent/tasks/{id}','接收签名的 Agent 任务结果','CallbackAccepted','TaskEvent',public=True,parameters=[task_id]+[{"name":name,"in":"header","required":True,"schema":string} for name in ['X-Callback-Timestamp','X-Callback-Event-Id','X-Callback-Signature']],description='HMAC-SHA256 签名原文为 timestamp + 换行 + eventId + 换行 + 原始 body。时间戳为 Unix 秒，前后 300 秒有效。相同事件和内容可重试。成功事件要求 result，失败事件要求 failure。')
provider={"name":"provider","in":"path","required":True,"schema":string}
operation('post',prefix+'/agent/oauth/{provider}/start','为已注册的提供方发起 PKCE 授权','OAuthStarted','OAuthStart',201,parameters=[provider])
operation('get',prefix+'/agent/oauth/flows/{id}','查询自己的授权流程','OAuthStatus',parameters=[task_id])
operation('get','/callbacks/oauth/{provider}','接收一次性 OAuth 授权回调',public=True,parameters=[provider,{"name":"state","in":"query","required":True,"schema":string},{"name":"code","in":"query","schema":string},{"name":"error","in":"query","schema":string}])
paths['/callbacks/oauth/{provider}']['get']['responses']['200']={"description":"返回静态成功页面，无令牌","content":{"text/html":{"schema":string}}}
operation('get',prefix+'/agent/connections','列出当前用户的授权连接，不包含令牌',obj({"items":{"type":"array","items":ref('Connection')}},['items']))
operation('delete',prefix+'/agent/connections/{id}','删除本服务保存的授权凭证',status=204,parameters=[task_id])
speech_uploads=prefix+'/speech/uploads'
speech_upload=speech_uploads+'/{id}'
operation('post',speech_uploads,'申请单个音频对象的临时上传凭证','SpeechUploadTicket','SpeechUpload',201,public=True)
operation('post',speech_upload+'/recognize','幂等创建转写任务','SpeechTaskStatus','SpeechRecognize',202,parameters=[task_id])
operation('get',speech_upload+'/task','查询转写状态及结果','SpeechTask',parameters=[task_id])
operation('delete',speech_upload,'删除临时音频并取消未结束的任务',status=204,parameters=[task_id])
for method,path in [('post',speech_upload+'/recognize'),('get',speech_upload+'/task'),('delete',speech_upload)]:
 paths[path][method]['security']=[{'speechCapability':[]}]
for route,label in [('/healthz','存活检查'),('/readyz','数据库就绪检查')]:operation('get',route,label,obj({'status':string},['status']),public=True)
document={"openapi":"3.1.0","info":{"title":"拾光随记后端 API","version":"0.1.0","description":"用户名密码账号、性别资料、加密用户配置及 Agent 回调。尚未内置模型执行器；OAuth 提供方须预先注册。"},"servers":[{"url":"http://127.0.0.1:8080"}],"security":[{"bearerAuth":[]}],"paths":paths,"components":{"securitySchemes":{"bearerAuth":{"type":"http","scheme":"bearer","description":"随机访问令牌，不是 JWT"}},"schemas":schemas}}
document['components']['securitySchemes']['speechCapability']={"type":"http","scheme":"bearer","description":"上传凭据中的单对象 deleteToken"}
target=Path(__file__).resolve().parents[1]/'openapi.json'
target.write_text(json.dumps(document,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
print('Generated OpenAPI 3.1 document with',sum(len(value) for value in paths.values()),'operations.')
