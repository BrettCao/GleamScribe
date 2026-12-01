package com.tianshu.miaoji;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.graphics.*;
import java.io.ByteArrayOutputStream;
import java.io.BufferedOutputStream;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import android.os.Handler;
import android.os.Looper;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;

/** BLE transport for the observed Mic Pro control protocol. Callbacks arrive on the main thread. */
@SuppressLint("MissingPermission")
public final class MicManager implements AutoCloseable {
  public interface Listener { default void onPreviewDevice(String address) {} void onState(String status, boolean connected, boolean recording); void onDevice(String address, String name); void onDeviceInfo(String name,String address,String firmware,String serial); void onError(String message); void onSettings(int[] values); default void onRecordingSlicesChanged() {} default void onRecordingTransfer(Recording recording,String status) {} default void onSettingAccepted(int attr,int index,int value) {} void onMessage(String message); void onBusy(boolean busy); void onRecordings(List<Recording> recordings); void onSyncStatus(String status); void onRecordingRemoved(Recording recording); void onRecordingSynced(Recording recording); void onWallpaper(Bitmap image); void onWallpaperProgress(int progress); void onWallpaperResult(String error); void onBattery(int percent); void onRemainingTime(long seconds); }
  public static final class Recording { public final String id; public final long durationMs,timestamp,deviceTimestamp; public final String localPath,storageKey; Recording(String id,long durationMs,long timestamp,String localPath,String storageKey){this.id=id;this.durationMs=durationMs;long millis=timestamp>0&&timestamp<100_000_000_000L?timestamp*1000:timestamp;this.deviceTimestamp=millis;this.timestamp=localPath!=null?new File(localPath).lastModified():millis>=1577836800000L?millis:0;this.localPath=localPath;this.storageKey=storageKey;} }
  private static final UUID SYNC_WRITE=UUID.fromString("b09b622d-7ada-4a94-91ba-78a82c416937"), SYNC_NOTIFY=UUID.fromString("99ac1ece-8cda-43d5-ac99-c2d5643542d0");
  private static final UUID SERVICE=UUID.fromString("e49a25f8-f69a-11e8-8eb2-f2801f1b9fd1"), WRITE=UUID.fromString("e49a25e0-f69a-11e8-8eb2-f2801f1b9fd1"), NOTIFY=UUID.fromString("e49a28e1-f69a-11e8-8eb2-f2801f1b9fd1"), CCC=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
  private final Context context; private final Listener listener; private final Handler main=new Handler(Looper.getMainLooper()); private final ExecutorService io=Executors.newSingleThreadExecutor(); private final ExecutorService cacheIo=Executors.newSingleThreadExecutor(); private final AtomicLong wallpaperRevision=new AtomicLong(); private final BlockingQueue<byte[]> events=new LinkedBlockingQueue<>(),syncEvents=new LinkedBlockingQueue<>(),syncDataEvents=new LinkedBlockingQueue<>();
  private final AtomicLong sessionEpoch=new AtomicLong(); private final ThreadLocal<Long> operationEpoch=new ThreadLocal<>();
  private void submitBle(Runnable action){long epoch=sessionEpoch.get();io.execute(()->{operationEpoch.set(epoch);try{action.run();}finally{operationEpoch.remove();}});}
  private void ensureCurrent() throws Exception{Long epoch=operationEpoch.get();if(epoch!=null&&epoch.longValue()!=sessionEpoch.get())throw new Exception("设备连接已变化");}
  private void postCurrent(Runnable action){Long running=operationEpoch.get();long epoch=running==null?sessionEpoch.get():running;main.post(()->{if(epoch==sessionEpoch.get())action.run();});}
  private final Map<String,BluetoothDevice> devices=new ConcurrentHashMap<>(); private BluetoothLeScanner scanner; private volatile boolean scanning=false; private volatile BluetoothGatt gatt; private volatile String deviceAddress=""; private volatile BluetoothGattCharacteristic wr,nt,syncWr,syncNt; private volatile boolean syncReady=false; private int pollCount=0;
  private final Set<String> deferredRecordingSync=ConcurrentHashMap.newKeySet();
  private static final class RecordingReadDeferred extends Exception { RecordingReadDeferred(){super("等待录音结束后同步");} }
  private volatile CountDownLatch writeLatch,descLatch,mtuLatch,infoReadLatch; private volatile UUID infoReadUuid; private volatile byte[] infoReadValue; private volatile int writeStatus=-1,descStatus=-1,mtu=23; private volatile boolean connected=false; private volatile byte[] identity; private int req=1,packetSequence=1; private final AtomicBoolean pollQueued=new AtomicBoolean(false);
  private final RecordingSegments segments=new RecordingSegments();
  private final AtomicBoolean splitQueued=new AtomicBoolean();
  private final RecordingCommands recordingCommands=new RecordingCommands();
  private volatile java.util.function.BooleanSupplier splitRestartAllowed=()->true;
  private final Runnable splitCheck=()->checkRecordingSplit();
  public void setRecordingSplit(int minutes,java.util.function.BooleanSupplier restartAllowed){
    splitRestartAllowed=restartAllowed;segments.configure(minutes,SystemClock.elapsedRealtime());scheduleSplitCheck();
  }
  public void checkRecordingSplit(){
    if(!splitQueued.compareAndSet(false,true))return;
    submitBle(()->{try{maybeSplitRecording();}catch(Exception e){error("录音切割失败："+e.getMessage());}finally{splitQueued.set(false);scheduleSplitCheck();}});
  }
  private void scheduleSplitCheck(){
    long deadline=connected?segments.deadline():-1;
    main.removeCallbacks(splitCheck);
    if(deadline>=0)main.postDelayed(splitCheck,Math.max(1000,deadline-SystemClock.elapsedRealtime()));
    try{RecordingSplitAlarm.update(context,deadline);}catch(Exception e){android.util.Log.w("MicSegments","alarm_unavailable");}
  }
  private void maybeSplitRecording()throws Exception{
    ensureCurrent();
    if(!connected)return;
    long now=SystemClock.elapsedRealtime(),deadline=segments.deadline();
    if(deadline<0||now<deadline||!splitRestartAllowed.getAsBoolean()||!segments.begin(now))return;
    long revision=recordingCommands.revision();int interval=segments.minutes();
    scheduleSplitCheck();postCurrent(()->listener.onBusy(true));
    try{
      // Refresh before stopping so a manually stopped recording is never restarted by a stale timer.
      refreshInternal();
      if(!segmentRestartAllowed(revision,interval)||!observedRecording)return;
      List<Recording> before=null;
      try{if(syncReady)before=readRecordingCatalog();}catch(Exception ignored){ensureCurrent();}
      final boolean[] stopped={false};rotatingRecording=true;
      try{
        RecordingRotation.run(()->segmentRestartAllowed(revision,interval),new RecordingRotation.Control(){
          public boolean stopAndConfirm()throws Exception{boolean ok=recordInternal(false,()->segmentRestartAllowed(revision,interval),true);stopped[0]=ok;ensureCurrent();return ok;}
          public boolean startAndConfirm(java.util.function.BooleanSupplier allowed)throws Exception{return recordInternal(true,allowed);}
        });
      }finally{
        try{if(stopped[0]&&before!=null&&connected&&syncReady){List<Recording> after=readRecordingCatalog();if(slices.captureCut(safeKey(deviceAddress),before,after,interval,observedRecording))postCurrent(()->listener.onRecordingSlicesChanged());}}
        catch(Exception ignored){android.util.Log.w("MicSegments","slice_catalog_unavailable");}
        finally{rotatingRecording=false;}
      }
    }finally{segments.finish(SystemClock.elapsedRealtime());scheduleSplitCheck();postCurrent(()->listener.onBusy(false));}
  }
  private volatile boolean observedRecording;
  private boolean rotatingRecording;
  private final RecordingSlices slices;
  private int[] settingsSnapshot;
  private final NoiseSettingState noiseSetting=new NoiseSettingState();
  private long settingsSnapshotEpoch=-1;
  private boolean segmentRestartAllowed(long revision,int interval){return connected&&recordingCommands.revision()==revision&&segments.minutes()==interval&&interval>0&&splitRestartAllowed.getAsBoolean();}
  public MicManager(Context context,Listener listener){this.context=context.getApplicationContext();this.listener=listener;this.slices=new RecordingSlices(this.context);String saved=ScreenOrientation.INSTANCE.previewAddress(this.context);if(!saved.isEmpty()){deviceAddress=saved;postCurrent(()->listener.onPreviewDevice(saved));loadCachedWallpaper(saved);}io.execute(()->{List<Recording> local=loadLocalRecordings();main.post(()->listener.onRecordings(local));});}
  private void state(String value,boolean c,boolean r){postCurrent(()->listener.onState(value,c,r));} private void error(String value){postCurrent(()->listener.onError(value));}
  public void scan(){
    try{
      BluetoothManager manager=(BluetoothManager)context.getSystemService(Context.BLUETOOTH_SERVICE);
      BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
      if(adapter==null||!adapter.isEnabled()){error("请先开启蓝牙");return;}
      stopScan();
      main.removeCallbacks(reconnectTask);
      // An unavailable saved device must not cancel a new-device discovery session.
      if(!connected&&gatt!=null)disconnect();
      devices.clear();scanner=adapter.getBluetoothLeScanner();
      if(scanner==null){error("无法启动蓝牙搜索");return;}
      scanning=true;
      ScanSettings settings=new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0).build();
      scanner.startScan(null,settings,scanCallback);
      state("正在搜索设备",false,false);
    }catch(SecurityException e){stopScan();error("请授予蓝牙和附近设备权限");}
    catch(Exception e){stopScan();error("搜索失败："+e.getMessage());}
  }
  private void discovered(ScanResult result){
    if(!scanning)return;
    try{
      BluetoothDevice device=result.getDevice();
      ScanRecord record=result.getScanRecord();
      String advertised=record==null?null:record.getDeviceName();
      android.os.ParcelUuid familyService=android.os.ParcelUuid.fromString("0000be80-0000-1000-8000-00805f9b34fb");
      boolean hasFamilyService=record!=null&&record.getServiceUuids()!=null&&record.getServiceUuids().contains(familyService);
      byte[] manufacturerData=record==null?null:record.getManufacturerSpecificData(0x0002);
      String name=MicProDiscovery.displayName(advertised,device.getName(),hasFamilyService,manufacturerData);
      if(name==null)return;
      String address=device.getAddress();
      if(devices.putIfAbsent(address,device)==null)main.post(()->{if(scanning)listener.onDevice(address,name);});
    }catch(SecurityException e){stopScan();error("蓝牙权限已变化，请重新授权后搜索");}
  }
  private final ScanCallback scanCallback=new ScanCallback(){
    @Override public void onScanResult(int type,ScanResult result){discovered(result);}
    @Override public void onBatchScanResults(List<ScanResult> results){for(ScanResult result:results)discovered(result);}
    @Override public void onScanFailed(int code){stopScan();error("搜索失败："+code);}
  };
  public void stopScan(){scanning=false;try{if(scanner!=null)scanner.stopScan(scanCallback);}catch(Exception ignored){}scanner=null;}
  public void cancelScan(){stopScan();connectSaved();}
  public void connect(String address){BluetoothDevice d=devices.get(address);if(d==null){error("设备已不可用，请重新搜索");return;}connectDevice(d,address);}
  private void connectDevice(BluetoothDevice device,String address){try{stopScan();String previous=deviceAddress;disconnect();deviceAddress=address;mtu=23;postCurrent(()->listener.onPreviewDevice(address));if(!address.equals(previous))postCurrent(()->listener.onWallpaper(null));loadCachedWallpaper(address);state("连接中",false,false);gatt=device.connectGatt(context,false,callback,BluetoothDevice.TRANSPORT_LE);if(gatt==null)throw new Exception("无法建立蓝牙连接");}catch(Exception e){gatt=null;state("未连接",false,false);error("连接失败："+e.getMessage());}}
  public String currentAddress(){return deviceAddress==null?"":deviceAddress;}
  public void connectSaved(){if(scanning||gatt!=null)return;String saved=context.getSharedPreferences("device_v1",0).getString("address","");if(saved==null||!BluetoothAdapter.checkBluetoothAddress(saved))return;try{BluetoothManager manager=(BluetoothManager)context.getSystemService(Context.BLUETOOTH_SERVICE);BluetoothAdapter adapter=manager==null?null:manager.getAdapter();if(adapter==null||!adapter.isEnabled()){state("等待蓝牙开启",false,false);return;}connectDevice(adapter.getRemoteDevice(saved),saved);}catch(SecurityException e){state("等待蓝牙权限",false,false);}catch(Exception e){state("连接失败",false,false);}}
  public void forgetAndDisconnect(){context.getSharedPreferences("device_v1",0).edit().remove("address").apply();stopScan();disconnect();}
  private final Runnable reconnectTask=()->connectSaved();
  public void disconnect(){sessionEpoch.incrementAndGet();main.post(()->listener.onBusy(false));main.removeCallbacks(poll);main.removeCallbacks(reconnectTask);connected=false;identity=null;observedRecording=false;recordingCommands.clear();segments.disconnect();deferredRecordingSync.clear();scheduleSplitCheck();events.clear();syncEvents.clear();syncDataEvents.clear();wr=null;nt=null;syncWr=null;syncNt=null;syncReady=false;BluetoothGatt old=gatt;gatt=null;if(old!=null)try{old.disconnect();old.close();}catch(Exception ignored){}state("未连接",false,false);}
  private final BluetoothGattCallback callback=new BluetoothGattCallback(){
    @Override public void onConnectionStateChange(BluetoothGatt g,int status,int newState){if(g!=gatt)return;if(newState==BluetoothProfile.STATE_CONNECTED&&status==0){try{g.discoverServices();}catch(SecurityException e){error("蓝牙权限已撤销");}}else{sessionEpoch.incrementAndGet();main.post(()->listener.onBusy(false));connected=false;identity=null;observedRecording=false;recordingCommands.clear();segments.disconnect();deferredRecordingSync.clear();scheduleSplitCheck();syncReady=false;events.clear();syncEvents.clear();syncDataEvents.clear();wr=null;nt=null;syncWr=null;syncNt=null;main.removeCallbacks(poll);try{g.close();}catch(Exception ignored){}gatt=null;state("连接已断开",false,false);String saved=context.getSharedPreferences("device_v1",0).getString("address","");if(saved!=null&&!saved.isEmpty()&&saved.equals(deviceAddress)){main.removeCallbacks(reconnectTask);main.postDelayed(reconnectTask,5000);}}}
    @Override public void onServicesDiscovered(BluetoothGatt g,int status){if(g!=gatt)return;BluetoothGattService svc=g.getService(SERVICE);if(status!=0||svc==null){error("未发现麦克风控制服务");return;}wr=svc.getCharacteristic(WRITE);nt=svc.getCharacteristic(NOTIFY);if(wr==null||nt==null){error("设备缺少控制特征");return;}for(BluetoothGattService candidate:g.getServices()){if(syncWr==null)syncWr=candidate.getCharacteristic(SYNC_WRITE);if(syncNt==null)syncNt=candidate.getCharacteristic(SYNC_NOTIFY);}submitBle(()->init(g));}
    @Override public void onMtuChanged(BluetoothGatt g,int m,int status){if(g!=gatt)return;if(status==0)mtu=m;android.util.Log.i("MicSync","negotiated_mtu="+mtu+" status="+status);CountDownLatch l=mtuLatch;if(l!=null)l.countDown();}
    @Override public void onPhyUpdate(BluetoothGatt g,int txPhy,int rxPhy,int status){if(g==gatt)android.util.Log.i("MicSync","phy_tx="+txPhy+" phy_rx="+rxPhy+" status="+status);}
    @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){if(g!=gatt)return;descStatus=status;CountDownLatch l=descLatch;if(l!=null)l.countDown();}
    @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status){if(g!=gatt)return;writeStatus=status;CountDownLatch l=writeLatch;if(l!=null)l.countDown();}
    private void onInfoRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value,int status){if(g!=gatt||infoReadUuid==null||!infoReadUuid.equals(c.getUuid()))return;infoReadValue=status==BluetoothGatt.GATT_SUCCESS&&value!=null?Arrays.copyOf(value,value.length):null;CountDownLatch latch=infoReadLatch;if(latch!=null)latch.countDown();}
    @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,int status){onInfoRead(g,c,c.getValue(),status);}
    @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value,int status){onInfoRead(g,c,value,status);}
    @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){if(g==gatt)received(c,c.getValue());}
    @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){if(g==gatt)received(c,value);}
  };
  private final Runnable poll=new Runnable(){@Override public void run(){if(!connected)return;if(pollQueued.compareAndSet(false,true))submitBle(()->{try{if(connected){refreshInternal();if(++pollCount%4==0){readTelemetry();if(syncReady)readRecordingsInternal();}}}catch(Exception ignored){}finally{pollQueued.set(false);}});main.postDelayed(this,5000);}};
  private void received(BluetoothGattCharacteristic characteristic,byte[] value){if(value!=null){BlockingQueue<byte[]> inbox=SYNC_NOTIFY.equals(characteristic.getUuid())?(value.length>3&&(value[0]&255)==0xaa&&(value[1]&255)==0x10&&(value[2]&255)==6?syncDataEvents:syncEvents):events;inbox.offer(Arrays.copyOf(value,value.length));}}
  private void init(BluetoothGatt g){try{ensureCurrent();if(g!=gatt)throw new Exception("设备连接已变化");mtuLatch=new CountDownLatch(1);if(g.requestMtu(517))mtuLatch.await(4,TimeUnit.SECONDS);mtuLatch=null;ensureCurrent();if(!g.setCharacteristicNotification(nt,true))throw new Exception("无法启用设备通知");BluetoothGattDescriptor d=nt.getDescriptor(CCC);if(d==null)throw new Exception("通知描述符不存在");descLatch=new CountDownLatch(1);descStatus=-1;d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);if(!g.writeDescriptor(d)||!descLatch.await(5,TimeUnit.SECONDS)||descStatus!=0)throw new Exception("启用通知失败");descLatch=null;ensureCurrent();connected=true;byte[] ans=request(0x1001,new byte[0],5000);if(ans.length<60)throw new Exception("设备信息响应不完整");identity=new byte[32];System.arraycopy(ans,12,identity,0,16);System.arraycopy(ans,44,identity,16,16);try{restoreNoiseSelection();}catch(Exception noiseError){ensureCurrent();error("恢复降噪失败："+noiseError.getMessage());}refreshInternal();ensureCurrent();context.getSharedPreferences("device_v1",0).edit().putString("address",deviceAddress).apply();String controlVersion=DeviceInfoProtocol.candidateFirmware(ans);try{readDeviceInfo(g,controlVersion);}catch(Exception infoError){ensureCurrent();String address=deviceAddress;postCurrent(()->listener.onDeviceInfo("",address,controlVersion,""));}ensureCurrent();readTelemetry();try{initSync(g);}catch(Exception syncError){ensureCurrent();syncReady=false;postCurrent(()->listener.onSyncStatus("录音列表暂不可用"));}ensureCurrent();if(syncReady){try{readRecordingsInternal();}catch(Exception syncError){ensureCurrent();postCurrent(()->listener.onSyncStatus("录音列表暂不可用"));}}ensureCurrent();try{readWallpaperInternal();}catch(Exception wallpaperError){android.util.Log.w("MicWallpaper","读取图案失败："+wallpaperError.getMessage());ensureCurrent();}ensureCurrent();main.removeCallbacks(poll);main.postDelayed(poll,5000);}catch(Exception e){Long epoch=operationEpoch.get();if(epoch!=null&&epoch==sessionEpoch.get()&&g==gatt){connected=false;gatt=null;try{g.close();}catch(Exception ignored){}state("连接初始化失败",false,false);error(e.getMessage());String saved=context.getSharedPreferences("device_v1",0).getString("address","");if(saved!=null&&saved.equals(deviceAddress))main.postDelayed(reconnectTask,5000);}}}
  private void readTelemetry()throws Exception{
    try{int value=DeviceTelemetryProtocol.battery(request(0x1005,new byte[0],5000));postCurrent(()->listener.onBattery(value));}catch(Exception e){ensureCurrent();try{readBattery(gatt);}catch(Exception ignored){ensureCurrent();}}
    try{long value=DeviceTelemetryProtocol.remainingSeconds(request(0x1007,new byte[0],5000));postCurrent(()->listener.onRemainingTime(value));}catch(Exception e){ensureCurrent();}
  }
  private void readBattery(BluetoothGatt g)throws Exception{
    if(g==null)return;BluetoothGattService service=g.getService(UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"));if(service==null)return;
    BluetoothGattCharacteristic c=service.getCharacteristic(UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb"));if(c==null||(c.getProperties()&BluetoothGattCharacteristic.PROPERTY_READ)==0)return;
    infoReadUuid=c.getUuid();infoReadValue=null;CountDownLatch latch=new CountDownLatch(1);infoReadLatch=latch;
    try{if(!g.readCharacteristic(c)||!latch.await(2,TimeUnit.SECONDS))return;ensureCurrent();byte[] value=infoReadValue;if(value!=null&&value.length>0){int percent=value[0]&255;if(percent<=100)postCurrent(()->listener.onBattery(percent));}}
    finally{infoReadLatch=null;infoReadUuid=null;infoReadValue=null;}
  }
  private String readInfoString(BluetoothGatt g,BluetoothGattService service,String uuid)throws Exception{
    ensureCurrent();if(service==null)return "";BluetoothGattCharacteristic c=service.getCharacteristic(UUID.fromString(uuid));if(c==null||(c.getProperties()&BluetoothGattCharacteristic.PROPERTY_READ)==0)return "";
    infoReadUuid=c.getUuid();infoReadValue=null;CountDownLatch latch=new CountDownLatch(1);infoReadLatch=latch;
    try{if(!g.readCharacteristic(c)||!latch.await(2,TimeUnit.SECONDS))return "";ensureCurrent();byte[] value=infoReadValue;if(value==null||value.length==0||value.length>128)return "";String result=new String(value,StandardCharsets.UTF_8).replace("\u0000","").trim();for(int i=0;i<result.length();i++)if(Character.isISOControl(result.charAt(i)))return "";return result;}
    finally{infoReadLatch=null;infoReadUuid=null;infoReadValue=null;}
  }
  private void readDeviceInfo(BluetoothGatt g,String controlVersion)throws Exception{
    ensureCurrent();String name="";try{name=g.getDevice().getName();}catch(SecurityException ignored){}if(name==null)name="";
    BluetoothGattService service=g.getService(UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb"));
    String firmware=readInfoString(g,service,"00002a26-0000-1000-8000-00805f9b34fb");
    String serial=readInfoString(g,service,"00002a25-0000-1000-8000-00805f9b34fb");if(serial.isEmpty())try{serial=DeviceTelemetryProtocol.serial(request(0x1009,new byte[0],5000));}catch(Exception e){ensureCurrent();}ensureCurrent();String shownName=name,shownAddress=deviceAddress,shownFirmware=firmware.isEmpty()?controlVersion:firmware,shownSerial=serial;postCurrent(()->listener.onDeviceInfo(shownName,shownAddress,shownFirmware,shownSerial));
  }
  private static void le16(byte[] b,int p,int n){b[p]=(byte)n;b[p+1]=(byte)(n>>8);} private static int u16(byte[] b,int p){return(b[p]&255)|((b[p+1]&255)<<8);}
  private byte[] frame(int type,byte[] body){return frame(type,0,body);} private byte[] frame(int type,int field,byte[] body){byte[] b=new byte[9+body.length];b[0]=(byte)0xfe;b[1]=(byte)0xef;b[2]=1;le16(b,3,type);le16(b,5,field);le16(b,7,body.length);System.arraycopy(body,0,b,9,body.length);return b;}
  private void write(byte[] data)throws Exception{writeTo(wr,data);} private void writeTo(BluetoothGattCharacteristic characteristic,byte[] data)throws Exception{ensureCurrent();BluetoothGatt g=gatt;ensureCurrent();if(!connected||g==null||characteristic==null)throw new Exception("设备未连接");if(data.length>mtu-3)throw new Exception("设备 MTU 不足");writeLatch=new CountDownLatch(1);writeStatus=-1;characteristic.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);characteristic.setValue(data);if(!g.writeCharacteristic(characteristic))throw new Exception("写入未接受");if(!writeLatch.await(5,TimeUnit.SECONDS)||writeStatus!=0)throw new Exception("设备写入失败或超时");ensureCurrent();}
  private byte[] request(int type,byte[] args,int timeout)throws Exception{int id=req++&65535;byte[] body=new byte[args.length+2];le16(body,0,id);System.arraycopy(args,0,body,2,args.length);write(frame(type,body));long until=System.currentTimeMillis()+timeout;while(System.currentTimeMillis()<until){ensureCurrent();byte[] a=events.poll(Math.min(250,Math.max(1,until-System.currentTimeMillis())),TimeUnit.MILLISECONDS);if(a==null)continue;ensureCurrent();if(a.length<12||(a[0]&255)!=254||(a[1]&255)!=239||u16(a,3)!=type||u16(a,9)!=id)continue;if(a[11]!=0)throw new Exception("设备返回错误 "+(a[11]&255));return a;}throw new SettingUpdate.ReadTimeout("设备响应超时");}
  private byte[] readAttribute(int attr)throws Exception{return readAttribute(attr,6000);}
  private void restoreNoiseSelection()throws Exception{
    int saved=context.getSharedPreferences("device_noise_v1",0).getInt(deviceAddress,-1);
    if(saved<0||saved>2)return;
    byte[] current=readAttribute(0x1000);
    current[3]=(byte)saved;
    writeAttribute(0x1000,current);
    noiseSetting.accepted(operationEpoch.get(),saved);
  }
  private byte[] readAttribute(int attr,int timeout)throws Exception{byte[] ans=request(0x1014,new byte[]{(byte)attr,(byte)(attr>>8)},timeout);int size=attr==0x1000?6:12;if(identity==null||ans.length<46+size||u16(ans,44)!=attr)throw new Exception("设备配置响应格式不符");for(int i=0;i<32;i++)if(ans[12+i]!=identity[i])throw new Exception("设备身份不匹配");return noiseSetting.merge(sessionEpoch.get(),attr,Arrays.copyOfRange(ans,46,46+size));}
  private void writeAttribute(int attr,byte[] value)throws Exception{byte[] args=new byte[35+value.length];args[0]=1;le16(args,1,attr);System.arraycopy(identity,0,args,3,32);System.arraycopy(value,0,args,35,value.length);request(0x1015,args,6000);}
  private void publishAttribute(int attr,byte[] data)throws Exception{
    ensureCurrent();long epoch=sessionEpoch.get();
    if(settingsSnapshot==null||settingsSnapshotEpoch!=epoch){settingsSnapshot=new int[18];Arrays.fill(settingsSnapshot,-1);settingsSnapshotEpoch=epoch;}
    int offset=attr==0x1000?0:6;
    for(int i=0;i<data.length;i++)settingsSnapshot[offset+i]=data[i]&255;
    int[] values=Arrays.copyOf(settingsSnapshot,settingsSnapshot.length);
    postCurrent(()->listener.onSettings(values));if(attr==0x1000)observeRecording(data[0]==1);
  }
  private void refreshInternal()throws Exception{publishAttribute(0x1000,readAttribute(0x1000));publishAttribute(0x1012,readAttribute(0x1012));}
  private void observeRecording(boolean active){boolean wasActive=observedRecording;observedRecording=active;segments.observe(active,SystemClock.elapsedRealtime());scheduleSplitCheck();state("已连接",true,active);
    if(!active&&!rotatingRecording){try{slices.end(safeKey(deviceAddress));}catch(Exception ignored){}if(wasActive&&syncReady)submitBle(()->{try{if(connected&&syncReady)readRecordingsInternal();}catch(Exception ignored){}});}
  }
  public void setSetting(int attr,int index,int value){submitBle(()->{
    JSONObject diagnostic=new JSONObject();JSONArray reads=new JSONArray();long started=SystemClock.elapsedRealtime();
    try{
      diagnostic.put("attribute",attr).put("index",index).put("requested",value).put("reads",reads);
      postCurrent(()->listener.onBusy(true));
      SettingUpdate.Result result=SettingUpdate.apply(attr,index,value,new SettingUpdate.Control(){
        public byte[] read(int attribute,int timeout)throws Exception{
          byte[] actual=readAttribute(attribute,timeout);
          JSONObject sample=new JSONObject();JSONArray fields=new JSONArray();for(byte field:actual)fields.put(field&255);
          sample.put("elapsedMs",SystemClock.elapsedRealtime()-started).put("values",fields);reads.put(sample);
          android.util.Log.i("MicSettings","attr="+attribute+" index="+index+" requested="+value+" fields="+fields);
          return actual;
        }
        public void write(int attribute,byte[] changed)throws Exception{writeAttribute(attribute,changed);if(attribute==0x1000&&index==3){noiseSetting.accepted(operationEpoch.get(),value);context.getSharedPreferences("device_noise_v1",0).edit().putInt(deviceAddress,value).apply();}diagnostic.put("acknowledged",true);}
        public void observed(byte[] actual)throws Exception{publishAttribute(attr,actual);}
        public long now(){return SystemClock.elapsedRealtime();}
        public void sleep(long millis)throws Exception{Thread.sleep(millis);ensureCurrent();}
      });
      diagnostic.put("confirmed",result.confirmed).put("actual",result.actual);
      if(!result.confirmed&&attr==0x1000&&index==3){
        diagnostic.put("confirmationUnavailable",true);
        postCurrent(()->listener.onSettingAccepted(attr,index,value));
      }else if(!result.confirmed){
        if(result.actual<0)throw new Exception("命令已发送，但读回超时，请稍后刷新");
        throw new Exception("设备读回值未生效（请求 "+settingLabel(attr,index,value)+"，实际 "+settingLabel(attr,index,result.actual)+"）");
      }
    }catch(Exception e){try{diagnostic.put("error",e.getMessage());}catch(Exception ignored){}error("设置失败："+e.getMessage());}
    finally{
      postCurrent(()->listener.onBusy(recordingCommands.hasPending(sessionEpoch.get())));
      // Last operation only; no device identity, account data or audio is recorded.
      String report=diagnostic.toString();cacheIo.execute(()->{try(FileOutputStream out=new FileOutputStream(new File(context.getCacheDir(),"settings-diagnostic.json"))){out.write(report.getBytes(StandardCharsets.UTF_8));}catch(Exception ignored){}});
    }
  });}
  private static String settingLabel(int attr,int index,int value){
    if(attr==0x1000&&index==3){String[] labels={"关闭","弱","强"};if(value>=0&&value<labels.length)return labels[value];}
    return Integer.toString(value);
  }
  public void refresh(){submitBle(()->{try{refreshInternal();}catch(Exception e){error("读取配置失败："+e.getMessage());}});}
  public void record(boolean start){
    RecordingCommands.Request request=recordingCommands.offer(sessionEpoch.get(),start);
    main.post(()->listener.onBusy(true));submitBle(()->performRecordCommand(request));
  }
  private void performRecordCommand(RecordingCommands.Request request){
    try{
      ensureCurrent();if(!recordingCommands.claim(request,sessionEpoch.get()))return;
      recordInternal(request.start,()->recordingCommands.revision()==request.revision);
    }catch(Exception e){error("录音控制失败："+e.getMessage());}
    finally{postCurrent(()->listener.onBusy(recordingCommands.hasPending(sessionEpoch.get())));}
  }
  private void drainRecordingCommand()throws Exception{
    ensureCurrent();RecordingCommands.Request request=recordingCommands.next(sessionEpoch.get());
    if(request!=null)performRecordCommand(request);
  }
  private void recordInternal(boolean start)throws Exception{recordInternal(start,()->true);}
  private boolean recordInternal(boolean start,java.util.function.BooleanSupplier allowWrite)throws Exception{return recordInternal(start,allowWrite,false);}
  private boolean recordInternal(boolean start,java.util.function.BooleanSupplier allowWrite,boolean requireTransition)throws Exception{
    byte[] value=readAttribute(0x1000);if(!allowWrite.getAsBoolean())return false;
    if(requireTransition&&(value[0]&255)==(start?1:0)){refreshInternal();return false;}
    value[0]=(byte)(start?1:0);writeAttribute(0x1000,value);
    boolean confirmed=false;
    for(int attempt=0;attempt<8;attempt++){Thread.sleep(500);byte[] latest=readAttribute(0x1000);if((latest[0]&255)==(start?1:0)){confirmed=true;break;}}
    refreshInternal();if(!confirmed)throw new Exception("设备尚未确认录音状态，请检查麦克风");return true;
  }
  private void initSync(BluetoothGatt g)throws Exception{ensureCurrent();if(syncWr==null||syncNt==null){postCurrent(()->listener.onSyncStatus("设备未提供录音列表通道"));return;}if(!g.setCharacteristicNotification(syncNt,true))throw new Exception("录音通知开启失败");BluetoothGattDescriptor d=syncNt.getDescriptor(CCC);if(d==null)throw new Exception("录音通知描述符不存在");descLatch=new CountDownLatch(1);descStatus=-1;d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);if(!g.writeDescriptor(d)||!descLatch.await(5,TimeUnit.SECONDS)||descStatus!=0)throw new Exception("录音通知开启失败");descLatch=null;ensureCurrent();syncReady=true;}
  private byte[] waitSyncFrame(int type)throws Exception{return waitSyncFrame(5,type,6000);} private byte[] waitSyncFrame(int group,int type,long timeout)throws Exception{long until=System.currentTimeMillis()+timeout;while(System.currentTimeMillis()<until){ensureCurrent();byte[] frame=(group==6?syncDataEvents:syncEvents).poll(Math.min(250,Math.max(1,until-System.currentTimeMillis())),TimeUnit.MILLISECONDS);if(frame==null)continue;ensureCurrent();if(frame.length<12||(frame[0]&255)!=0xaa||(frame[1]&255)!=0x10||(frame[2]&255)!=group||(frame[3]&255)!=type)continue;try{SyncProtocol.validateResponse(frame,group,type);}catch(IllegalArgumentException invalid){throw new Exception("录音响应长度或校验错误");}return frame;}throw new Exception("设备录音列表响应超时");}
  private List<Recording> readRecordingCatalog()throws Exception{int offset=0,total=0;List<Recording> result=new ArrayList<>();Set<String> seen=new HashSet<>();for(int page=0;page<100;page++){writeTo(syncWr,SyncProtocol.listRequest(offset));byte[] response=waitSyncFrame(0x61);int size=u16(response,6);JSONObject content=new JSONObject(new String(response,10,size-2,StandardCharsets.UTF_8));if(content.optInt("status",-1)!=0)throw new Exception("设备拒绝读取录音列表（状态码 "+content.optInt("status",-1)+"）");total=content.getInt("total");if(total<0||total>10000)throw new Exception("录音列表数量异常");JSONArray files=content.getJSONArray("files");if(files.length()==0&&offset<total)throw new Exception("录音列表分页不完整");for(int i=0;i<files.length();i++){JSONObject file=files.getJSONObject(i);String id=file.getString("id");if(seen.add(id)&&!isRecordingHidden(recordingKey(id)))result.add(new Recording(id,file.optLong("duration_ms"),file.optLong("ts"),localRecording(id),recordingKey(id)));}offset+=files.length();if(offset>=total)break;}if(offset<total)throw new Exception("录音列表页数过多");return result;}
  private void readRecordingsInternal()throws Exception{
    List<Recording> result=readRecordingCatalog();
    if(slices.catalog(safeKey(deviceAddress),result))postCurrent(()->listener.onRecordingSlicesChanged());
    result.sort((a,b)->Long.compare(b.timestamp,a.timestamp));publishRecordings(result);
    boolean failed=false,waiting=false;
    for(Recording r:result){
      if(!isAutoSyncEnabled()&&!deferredRecordingSync.contains(r.storageKey))continue;
      if(!connected||!syncReady){failed=true;break;}
      if(r.localPath==null){
        try{
          postCurrent(()->listener.onSyncStatus("正在同步录音…"));downloadRecording(r);deferredRecordingSync.remove(r.storageKey);
          postCurrent(()->listener.onRecordingSynced(new Recording(r.id,r.durationMs,r.timestamp,localRecordingByKeyUnchecked(r.storageKey),r.storageKey)));publishRecordings(result);
        }catch(RecordingReadDeferred e){deferredRecordingSync.add(r.storageKey);waiting=true;break;}
        catch(Exception e){android.util.Log.w("MicSync","同步失败："+e.getMessage());failed=true;break;}
      }else deferredRecordingSync.remove(r.storageKey);
    }
    boolean incomplete=failed,deferred=waiting;publishRecordings(result);boolean automatic=isAutoSyncEnabled();
    postCurrent(()->listener.onSyncStatus(deferred?"等待录音结束后同步":incomplete?"录音同步未完成，将稍后重试":!automatic?"自动同步已关闭":"录音已同步"));
  }
  private static String safeKey(String value)throws Exception{byte[] hash=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte b:hash)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}
  public void syncRecording(Recording recording){
    submitBle(()->{try{ensureCurrent();if(!connected||!syncReady)throw new Exception("请先连接麦克风");if(recording.storageKey==null||!recording.storageKey.equals(recordingKey(recording.id)))throw new Exception("录音不属于当前设备");if(isRecordingHidden(recording.storageKey))throw new Exception("录音已删除");if(localRecordingByKey(recording.storageKey)!=null){readRecordingsInternal();return;}postCurrent(()->listener.onSyncStatus("正在同步录音…"));downloadRecording(recording);deferredRecordingSync.remove(recording.storageKey);postCurrent(()->listener.onRecordingSynced(new Recording(recording.id,recording.durationMs,recording.timestamp,localRecordingByKeyUnchecked(recording.storageKey),recording.storageKey)));readRecordingsInternal();}catch(Exception e){if(e instanceof RecordingReadDeferred)deferredRecordingSync.add(recording.storageKey);postCurrent(()->listener.onRecordingTransfer(recording,syncFailureLabel(e)));postCurrent(()->listener.onSyncStatus(e instanceof RecordingReadDeferred?"等待录音结束后同步":isAutoSyncEnabled()?"录音同步未完成，将稍后重试":"自动同步已关闭"));}});
  }
  public boolean isAutoSyncEnabled(){return context.getSharedPreferences("recording_options_v1",0).getBoolean("auto_extract",false);}
  public void setAutoSyncEnabled(boolean enabled){context.getSharedPreferences("recording_options_v1",0).edit().putBoolean("auto_extract",enabled).apply();if(enabled){submitBle(()->{try{if(connected&&syncReady)readRecordingsInternal();}catch(Exception e){error("读取录音失败："+e.getMessage());}});}else submitBle(()->{if(!isAutoSyncEnabled())postCurrent(()->listener.onSyncStatus("自动同步已关闭"));});}
  private boolean isRecordingHidden(String key){return context.getSharedPreferences("recordings_v1",0).getBoolean("hidden_"+key,false);}
  public void deleteRecording(Recording recording){io.execute(()->{try{File dir=new File(context.getFilesDir(),"recordings");String key;key=recording.storageKey;if(key==null||!key.matches("[0-9a-f]{64}"))throw new Exception("录音标识无效");if(recording.localPath!=null){File actual=new File(recording.localPath);File expected=new File(dir,key+".ogg");if(!expected.getCanonicalPath().equals(actual.getCanonicalPath()))throw new Exception("录音路径无效");}File local=new File(dir,key+".ogg");if(local.exists()&&!local.delete())throw new Exception("无法删除本地文件");if(!context.getSharedPreferences("recordings_v1",0).edit().putBoolean("hidden_"+key,true).remove(key).remove("m_"+key).commit())throw new Exception("无法保存删除状态");main.post(()->listener.onRecordingRemoved(recording));}catch(Exception e){error("删除录音失败："+e.getMessage());}});}
  private String recordingKey(String id)throws Exception{return safeKey(deviceAddress+"\n"+id);}
  private List<Recording> loadLocalRecordings(){List<Recording> result=new ArrayList<>();for(Map.Entry<String,?> entry:context.getSharedPreferences("recordings_v1",0).getAll().entrySet()){if(!entry.getKey().startsWith("m_")||!(entry.getValue() instanceof String))continue;try{JSONObject meta=new JSONObject((String)entry.getValue());String key=entry.getKey().substring(2);if(isRecordingHidden(key))continue;File file=new File(new File(context.getFilesDir(),"recordings"),key+".ogg");if(file.isFile()&&file.length()==meta.getLong("size"))result.add(new Recording(meta.getString("id"),meta.optLong("duration"),meta.optLong("timestamp"),file.getAbsolutePath(),key));}catch(Exception ignored){}}result.sort((a,b)->Long.compare(b.timestamp,a.timestamp));return Collections.unmodifiableList(result);}
  private void publishRecordings(List<Recording> remote)throws Exception{LinkedHashMap<String,Recording> merged=new LinkedHashMap<>();for(Recording r:remote){String path=localRecordingByKey(r.storageKey);Recording value=new Recording(r.id,r.durationMs,r.timestamp,path,r.storageKey);merged.put(r.storageKey,value);}for(Recording r:loadLocalRecordings())if(!merged.containsKey(r.storageKey))merged.put(r.storageKey,r);List<Recording> ordered=new ArrayList<>(merged.values());ordered.sort((a,b)->Long.compare(b.timestamp,a.timestamp));List<Recording> published=Collections.unmodifiableList(ordered);postCurrent(()->listener.onRecordings(published));}
  private String localRecordingByKeyUnchecked(String key){try{return localRecordingByKey(key);}catch(Exception e){return null;}}
  private String localRecording(String id)throws Exception{return localRecordingByKey(recordingKey(id));} private String localRecordingByKey(String key)throws Exception{if(isRecordingHidden(key))return null;long expected=context.getSharedPreferences("recordings_v1",0).getLong(key,-1);File file=new File(new File(context.getFilesDir(),"recordings"),key+".ogg");return expected>=0&&file.isFile()&&file.length()==expected?file.getAbsolutePath():null;}
  private byte[] syncRequest(int type,byte[] data){return SyncProtocol.request(type,2,data);}
  // Connection hints are optional. Unsupported phones/peripherals keep their negotiated link.
  private void setTransferPriority(BluetoothGatt transferGatt,boolean high){
    if(transferGatt==null||transferGatt!=gatt)return;
    try{
      boolean accepted=transferGatt.requestConnectionPriority(high?BluetoothGatt.CONNECTION_PRIORITY_HIGH:BluetoothGatt.CONNECTION_PRIORITY_BALANCED);
      android.util.Log.i("MicSync","transfer_priority="+(high?"high":"balanced")+" accepted="+accepted);
      if(high){BluetoothManager manager=(BluetoothManager)context.getSystemService(Context.BLUETOOTH_SERVICE);BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
        if(adapter!=null&&adapter.isLe2MPhySupported())transferGatt.setPreferredPhy(BluetoothDevice.PHY_LE_2M_MASK,BluetoothDevice.PHY_LE_2M_MASK,BluetoothDevice.PHY_OPTION_NO_PREFERRED);
      }
    }catch(Exception ignored){android.util.Log.i("MicSync","link_hint_unavailable");}
  }
  private void downloadRecording(Recording item)throws Exception{
    ensureCurrent();BluetoothGatt transferGatt=gatt;setTransferPriority(transferGatt,true);
    postCurrent(()->listener.onRecordingTransfer(item,"同步中"));
    JSONObject diagnostic=new JSONObject().put("recording_at_start",observedRecording).put("mtu",mtu).put("stage","prepare").put("started_at",System.currentTimeMillis());
    try{downloadRecordingInternal(item,diagnostic);diagnostic.put("result","success");}
    catch(Exception e){diagnostic.put("result","failure").put("error",syncFailureLabel(e));android.util.Log.w("MicSync","download_failed stage="+diagnostic.optString("stage")+" recording="+observedRecording+" reason="+syncFailureLabel(e));postCurrent(()->listener.onRecordingTransfer(item,syncFailureLabel(e)));throw e;}
    finally{setTransferPriority(transferGatt,false);diagnostic.put("recording_at_end",observedRecording);String report=diagnostic.toString();cacheIo.execute(()->{android.util.AtomicFile file=new android.util.AtomicFile(new File(context.getCacheDir(),"sync-diagnostic.json"));FileOutputStream out=null;try{out=file.startWrite();out.write(report.getBytes(StandardCharsets.UTF_8));file.finishWrite(out);}catch(Exception ignored){if(out!=null)file.failWrite(out);}});}
  }
  private static String syncFailureLabel(Exception error){if(error instanceof RecordingReadDeferred)return error.getMessage();String detail=error.getMessage();if(detail==null||detail.isEmpty())detail="传输异常，请重试";return "同步失败 · "+detail.substring(0,Math.min(100,detail.length()));}
  private void downloadRecordingInternal(Recording item,JSONObject diagnostic)throws Exception{
    if(!item.storageKey.equals(recordingKey(item.id)))throw new Exception("设备已切换");
    byte[] id=item.id.getBytes(StandardCharsets.UTF_8);
    if(id.length==0||id.length>255)throw new Exception("录音标识无效");
    long started=SystemClock.elapsedRealtime();
    byte[] metadataRequest=new byte[1+id.length];metadataRequest[0]=(byte)id.length;System.arraycopy(id,0,metadataRequest,1,id.length);
    diagnostic.put("stage","metadata");writeTo(syncWr,syncRequest(0x62,metadataRequest));byte[] metadataFrame=waitSyncFrame(0x63);
    int metaLen=u16(metadataFrame,6);JSONObject meta=new JSONObject(new String(metadataFrame,10,metaLen-2,StandardCharsets.UTF_8));
    diagnostic.put("device_status",meta.optInt("status",-1));
    // Observed on this device: metadata status 3 during recording; identical file succeeds after stop.
    if(meta.optInt("status",-1)==3&&observedRecording)throw new RecordingReadDeferred();
    if(meta.optInt("status",-1)!=0)throw new Exception("设备拒绝读取音频（状态码 "+meta.optInt("status",-1)+"）");
    if(!item.id.equals(meta.optString("id"))||!"ogg".equalsIgnoreCase(meta.optString("format")))throw new Exception("录音元数据不匹配");
    long size=meta.getLong("size");int expectedCrc=meta.getInt("crc16");
    if(size<=0||size>200L*1024*1024||expectedCrc<0||expectedCrc>65535)throw new Exception("录音大小或校验值无效");
    byte[] begin=new byte[10+id.length];le32(begin,0,480);begin[9]=(byte)id.length;System.arraycopy(id,0,begin,10,id.length);
    diagnostic.put("stage","download_handshake").put("bytes",size);syncDataEvents.clear();writeTo(syncWr,syncRequest(0x64,begin));byte[] response=waitSyncFrame(0x65);
    if(response.length<13)throw new Exception("音频下载响应不完整");
    diagnostic.put("device_status",response[10]&255);
    if(response[10]!=0)throw new Exception("设备拒绝下载音频（状态码 "+(response[10]&255)+"）");
    if(response.length<32)throw new Exception("音频下载参数不完整");
    int chunk=u16(response,11);long responseSize=u32(response,13),packets=u32(response,21);
    if(responseSize!=size||u16(response,25)!=expectedCrc)throw new Exception("录音下载参数不匹配");
    File dir=new File(context.getFilesDir(),"recordings");
    if(!dir.isDirectory()&&!dir.mkdirs())throw new Exception("无法创建录音目录");
    String key=item.storageKey;File temp=new File(dir,key+".part"),target=new File(dir,key+".ogg");
    boolean valid=false;long dataStarted=SystemClock.elapsedRealtime(),lastProgress=dataStarted,nextRecordingPoll=dataStarted+5000;
    android.util.Log.i("MicSync","download_begin bytes="+size+" chunk="+chunk+" packets="+packets+" mtu="+mtu+" setup_ms="+(dataStarted-started));
    try{
      diagnostic.put("stage","receive");
      try(FileOutputStream file=new FileOutputStream(temp,false);BufferedOutputStream out=new BufferedOutputStream(file,64*1024)){
        RecordingDownload download=new RecordingDownload(out,size,chunk,packets,expectedCrc);
        while(!download.complete()){
          drainRecordingCommand();maybeSplitRecording();
          if(SystemClock.elapsedRealtime()>=nextRecordingPoll){
            try{observeRecording(readAttribute(0x1000)[0]==1);nextRecordingPoll=SystemClock.elapsedRealtime()+5000;}
            catch(Exception e){ensureCurrent();nextRecordingPoll=SystemClock.elapsedRealtime()+30000;android.util.Log.w("MicSync","recording_state_poll_deferred");}
          }
          download.accept(waitSyncFrame(6,0x66,15000));
          long now=SystemClock.elapsedRealtime();
          if(now-lastProgress>=500||download.complete()){
            int percent=download.percent();long rate=download.written()*1000/Math.max(1,now-dataStarted);
            String progress=String.format(Locale.ROOT,"正在同步录音 · %d%% · %.1f KB/s",percent,rate/1024.0);
            postCurrent(()->{listener.onSyncStatus(progress);listener.onRecordingTransfer(item,String.format(Locale.ROOT,"同步中 %d%%",percent));});lastProgress=now;
          }
        }
        download.verify();out.flush();file.getFD().sync();
      }
      long receivedAt=SystemClock.elapsedRealtime();
      try(java.io.FileInputStream in=new java.io.FileInputStream(temp)){
        if(in.read()!='O'||in.read()!='g'||in.read()!='g'||in.read()!='S')throw new Exception("录音文件格式不符");
      }
      byte[] finish=new byte[2+id.length];finish[0]=0;finish[1]=(byte)id.length;System.arraycopy(id,0,finish,2,id.length);
      diagnostic.put("stage","finish");writeTo(syncWr,syncRequest(0x68,finish));byte[] done=waitSyncFrame(0x69);
      if(done.length<13)throw new Exception("音频同步结束响应不完整");
      diagnostic.put("device_status",done[10]&255);
      if(done[10]!=0)throw new Exception("设备未确认同步结束（状态码 "+(done[10]&255)+"）");
      ensureCurrent();if(!temp.renameTo(target))throw new Exception("无法保存录音文件");
      JSONObject saved=new JSONObject().put("id",item.id).put("duration",item.durationMs).put("timestamp",item.timestamp).put("deviceTime",item.deviceTimestamp).put("deviceKey",safeKey(deviceAddress)).put("size",size);
      if(!context.getSharedPreferences("recordings_v1",0).edit().putLong(key,size).putString("m_"+key,saved.toString()).commit())throw new Exception("无法保存同步记录");
      valid=true;diagnostic.put("stage","complete");
      android.util.Log.i("MicSync","download_complete bytes="+size+" receive_ms="+(receivedAt-dataStarted)+" total_ms="+(SystemClock.elapsedRealtime()-started)+" bytes_per_second="+(size*1000/Math.max(1,receivedAt-dataStarted)));
    }finally{if(!valid&&temp.exists())temp.delete();}
  }
  private static long u32(byte[] b,int p){return ((long)b[p]&255)|(((long)b[p+1]&255)<<8)|(((long)b[p+2]&255)<<16)|(((long)b[p+3]&255)<<24);}
  private static void le32(byte[] b,int p,long value){for(int i=0;i<4;i++)b[p+i]=(byte)(value>>(8*i));}
  private static int crc(byte[] bytes){int c=0xffff;for(byte b:bytes){c^=b&255;for(int i=0;i<8;i++)c=(c>>>1)^((c&1)!=0?0x8408:0);}return c^0xffff;}
  public static Bitmap prepareScreenImage(Bitmap source,boolean natural){Bitmap cropped=square(source);try{return EInkPalette.convert(cropped,natural);}finally{if(cropped!=source)cropped.recycle();}}
  private static Bitmap square(Bitmap source){Bitmap result=Bitmap.createBitmap(240,240,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(result);canvas.drawColor(Color.WHITE);float scale=Math.max(240f/source.getWidth(),240f/source.getHeight());float w=source.getWidth()*scale,h=source.getHeight()*scale;canvas.drawBitmap(source,null,new RectF((240-w)/2,(240-h)/2,(240+w)/2,(240+h)/2),new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG));return result;}
  public static Bitmap prepareScreenUpload(Bitmap source){
    if(source.getWidth()==240&&source.getHeight()==240){
      boolean panelColors=true;
      for(int y=0;y<240&&panelColors;y++)for(int x=0;x<240;x++){int p=source.getPixel(x,y);if(p!=Color.BLACK&&p!=Color.WHITE&&p!=Color.RED&&p!=Color.YELLOW&&p!=Color.BLUE&&p!=Color.GREEN){panelColors=false;break;}}
      if(panelColors)return source.copy(Bitmap.Config.ARGB_8888,false);
    }
    Bitmap cropped=square(source);try{return EInkPalette.convert(cropped);}finally{cropped.recycle();}
  }
  private File wallpaperCacheFile(String address)throws Exception{return new File(new File(context.getFilesDir(),"wallpaper_cache"),safeKey(address)+".png");}
  private void loadCachedWallpaper(String address){
    long epoch=sessionEpoch.get(),revision=wallpaperRevision.get();cacheIo.execute(()->{try{File file=wallpaperCacheFile(address);if(!file.isFile()||file.length()<=0||file.length()>2*1024*1024)return;BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);if(bounds.outWidth!=240||bounds.outHeight!=240)return;Bitmap image=BitmapFactory.decodeFile(file.getAbsolutePath());if(image!=null)main.post(()->{if(epoch==sessionEpoch.get()&&revision==wallpaperRevision.get()&&address.equals(deviceAddress))listener.onWallpaper(image);});}catch(Exception ignored){}});
  }
  private void cacheWallpaper(String address,Bitmap image){
    try{File file=wallpaperCacheFile(address);File dir=file.getParentFile();if(!dir.isDirectory()&&!dir.mkdirs())return;android.util.AtomicFile atomic=new android.util.AtomicFile(file);FileOutputStream out=null;try{out=atomic.startWrite();if(!image.compress(Bitmap.CompressFormat.PNG,100,out))throw new Exception("缓存编码失败");out.flush();out.getFD().sync();atomic.finishWrite(out);}catch(Exception e){if(out!=null)atomic.failWrite(out);}}catch(Exception ignored){}
  }
  private void readWallpaperInternal()throws Exception{
    byte[] header=null;for(int attempt=0;attempt<4;attempt++){try{header=request(0x30,new byte[]{2,0,0,0,0},5000);break;}catch(Exception e){ensureCurrent();if(!"设备返回错误 1".equals(e.getMessage())||attempt==3)throw e;Thread.sleep(300);}}
    if(header==null||header.length<29||(header[12]&255)!=3)throw new Exception("设备未提供图片预览");long size=u32(header,17),packets=u32(header,25);int ackEvery=u16(header,23);
    if(size<=0||size>2*1024*1024||packets<=0||packets>10000||ackEvery<=0||ackEvery>100)throw new Exception("图片参数无效");
    ByteArrayOutputStream output=new ByteArrayOutputStream((int)size);
    for(int sequence=0;sequence<packets;sequence++){
      byte[] part=waitWallpaperPart(0x31);if(part.length<17||u16(part,9)!=sequence)throw new Exception("图片分包缺失或乱序");int length=u16(part,13);if(length<=0||part.length!=17+length||output.size()+length>size)throw new Exception("图片分包长度错误");output.write(part,17,length);
      if((sequence+1)%ackEvery==0||sequence+1==packets){byte[] ack=new byte[5];le16(ack,0,sequence);write(frame(0x31,packetSequence++&65535,ack));}
    }
    byte[] end=waitWallpaperPart(0x32);if(end.length<14||end[11]!=0)throw new Exception("图片接收未完成");byte[] png=output.toByteArray();if(png.length!=size||png.length<8||png[0]!=(byte)0x89||png[1]!='P'||png[2]!='N'||png[3]!='G')throw new Exception("图片数据无效");
    BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(png,0,png.length,bounds);if(bounds.outWidth!=240||bounds.outHeight!=240)throw new Exception("图片尺寸不符");Bitmap image=BitmapFactory.decodeByteArray(png,0,png.length);if(image==null)throw new Exception("图片解码失败");ensureCurrent();String address=deviceAddress;wallpaperRevision.incrementAndGet();cacheWallpaper(address,image);ensureCurrent();postCurrent(()->listener.onWallpaper(image));
  }
  private byte[] waitWallpaperPart(int type)throws Exception{long until=System.currentTimeMillis()+10000;while(System.currentTimeMillis()<until){ensureCurrent();byte[] data=events.poll(Math.min(250,Math.max(1,until-System.currentTimeMillis())),TimeUnit.MILLISECONDS);if(data==null)continue;ensureCurrent();if(data.length>=9&&(data[0]&255)==0xfe&&(data[1]&255)==0xef&&u16(data,3)==type&&u16(data,7)==data.length-9)return data;}throw new Exception("图片接收超时");}
  private byte[] waitImageAck(int sequence)throws Exception{long until=System.currentTimeMillis()+10000;while(System.currentTimeMillis()<until){ensureCurrent();byte[] frame=events.poll(Math.min(250,Math.max(1,until-System.currentTimeMillis())),TimeUnit.MILLISECONDS);if(frame==null)continue;ensureCurrent();if(frame.length>=14&&(frame[0]&255)==254&&(frame[1]&255)==239&&u16(frame,3)==0x21&&u16(frame,9)==sequence){if(frame[11]!=0||frame[12]!=0||frame[13]!=0)throw new Exception("图片分包响应异常");return frame;}}throw new Exception("图片分包响应超时");}
  private void uploadImage(int kind,int transfer,byte[] data,int base,int total)throws Exception{int chunk=213,count=(data.length+chunk-1)/chunk;byte[] begin=new byte[17];begin[0]=(byte)kind;le32(begin,1,transfer);le32(begin,5,data.length);le16(begin,9,crc(data));le16(begin,11,1);le32(begin,13,count);request(0x20,begin,10000);for(int i=0;i<count;i++){int offset=i*chunk,length=Math.min(chunk,data.length-offset);byte[] bytes=Arrays.copyOfRange(data,offset,offset+length),body=new byte[8+length];le16(body,0,i);le16(body,4,length);le16(body,6,crc(bytes));System.arraycopy(bytes,0,body,8,length);write(frame(0x21,packetSequence++&65535,body));waitImageAck(i);final int progress=Math.min(95,(int)((long)(base+offset+length)*95/total));postCurrent(()->listener.onWallpaperProgress(progress));}byte[] end=new byte[5];end[0]=(byte)kind;le32(end,1,transfer);request(0x22,end,10000);}
  public void sendImage(Bitmap source){sendImage(source,null);}
  public void sendImage(Bitmap source,java.util.function.Consumer<Boolean> completion){submitBle(()->{try{if(identity==null)throw new Exception("请先连接设备");if(mtu<233)throw new Exception("设备 MTU 不支持当前图案传输");Bitmap image=prepareScreenUpload(source);int blue=context.getSharedPreferences("screen_palette_v1",0).getInt("blue",5),green=context.getSharedPreferences("screen_palette_v1",0).getInt("green",6);byte[] pixels=new byte[24960];int n=0;for(int y=0;y<208;y++)for(int x=0;x<240;x+=2)pixels[n++]=(byte)((EInkPalette.deviceCode(image.getPixel(x,y),blue,green)<<4)|EInkPalette.deviceCode(image.getPixel(x+1,y),blue,green));ByteArrayOutputStream out=new ByteArrayOutputStream();if(!image.compress(Bitmap.CompressFormat.PNG,100,out))throw new Exception("图片编码失败");int transfer=(int)(System.currentTimeMillis()/1000);byte[] png=out.toByteArray();int total=pixels.length+png.length;uploadImage(2,transfer,pixels,0,total);uploadImage(3,transfer,png,pixels.length,total);byte[] finish=new byte[5];finish[0]=2;le32(finish,1,transfer);request(0x23,finish,10000);try{readWallpaperInternal();}catch(Exception readError){ensureCurrent();}postCurrent(()->{if(completion!=null)completion.accept(true);else listener.onWallpaperResult("");});}catch(Exception e){String reason="图案发送失败："+e.getMessage();postCurrent(()->{if(completion!=null)completion.accept(false);else listener.onWallpaperResult(reason);});}});}
  @Override public void close(){stopScan();disconnect();io.shutdownNow();cacheIo.shutdownNow();}
}
