package com.grandeur5w.performance;

import android.content.Context;import android.os.Binder;import android.os.SystemClock;
import java.util.Map;import java.util.concurrent.ArrayBlockingQueue;import java.util.concurrent.atomic.AtomicBoolean;import org.json.JSONObject;

/** One visible-screen reader. No OEM startup, setters, arbitrary transactions or socket output. */
final class LiveClient implements Runnable,BinderAccess.Sink {
    private static final AtomicBoolean LEASE=new AtomicBoolean(),EXPORT_LEASE=new AtomicBoolean();
    private static final Object START_GATE=new Object();
    final LiveModel model=new LiveModel();final ModeLatch modeLatch=new ModeLatch();private final InitialDisplayMode initialDisplay=new InitialDisplayMode();private long seenModeRevision=-1;private boolean hadLiveModeFeed;
    private volatile Double brakeReferenceBar=PressureRatio.DEFAULT_REFERENCE_BAR;private volatile boolean throttleProfileReady;
    private final Context context;private final AtomicBoolean active=new AtomicBoolean(true),datcActive=new AtomicBoolean();
    private final ArrayBlockingQueue<Temperature> temperatures=new ArrayBlockingQueue<Temperature>(64);
    private SharedCanStream.Subscription can;private final Object canGate=new Object();private final ArrayBlockingQueue<HscanFrameDecoder.Frame> frames=new ArrayBlockingQueue<HscanFrameDecoder.Frame>(256);private boolean canConnected;private long frameCount;private LiveLog log;private BinderAccess.Endpoint bcm,hscan,datc,usm;
    private Binder datcListener,cookie;private boolean datcAttempted;private volatile boolean datcTrusted;private long lastDiagnosticNs;private int samples;private final java.util.concurrent.atomic.AtomicInteger callbackDrops=new java.util.concurrent.atomic.AtomicInteger();private String lastGear="";
    private static final class Temperature {final float c;final int state;final long arrival;Temperature(float c,int s,long t){this.c=c;state=s;arrival=t;}}
    LiveClient(Context c){context=c.getApplicationContext();}
    void setBrakeReference(Double value){brakeReferenceBar=PressureRatio.validReference(value)?value:null;}
    static boolean workerActive(){return LEASE.get()||EXPORT_LEASE.get();}
    static boolean beginExport(){synchronized(START_GATE){if(workerActive())return false;EXPORT_LEASE.set(true);return true;}}
    static void endExport(){EXPORT_LEASE.set(false);}
    boolean start(){
        synchronized(START_GATE){if(!active.get()||EXPORT_LEASE.get()||!LEASE.compareAndSet(false,true))return false;}
        try{new Thread(this,"v039-performance-reader").start();return true;}
        catch(RuntimeException e){LEASE.set(false);throw e;}catch(Error e){LEASE.set(false);throw e;}
    }
    void stop(){synchronized(canGate){throttleProfileReady=false;active.set(false);ThrottleTrace.stop(this,"reader_stopped");}modeLatch.clear();datcActive.set(false);model.stop();/* Worker releases only this subscriber; background mode can remain active. */}
    boolean throttleReady(){synchronized(canGate){return active.get()&&throttleProfileReady&&canConnected;}}
    boolean startThrottleTrace(){synchronized(canGate){return throttleReady()&&ThrottleTrace.start(context,this);}}
    private static JSONObject obj(){return new JSONObject();}
    private static void put(JSONObject j,String k,Object v){try{j.put(k,v==null?JSONObject.NULL:v);}catch(Exception ignored){}}
    private void record(String type,JSONObject data){if(log!=null)log.event(type,data);}
    public void event(String type,JSONObject data){
        // Binder callbacks never wait on storage, JSON serialization or a UI queue.
        if("endpoint_dead".equals(type)||"binder_died".equals(type)){stop();return;}
        if("datc_callback_rejected".equals(type))datcTrusted=false;
    }
    public void datc(float[] values,int[] states,long at){
        if(datcActive.get()&&!temperatures.offer(new Temperature(values[4],states[4],at))){callbackDrops.incrementAndGet();datcTrusted=false;}
    }
    private BinderAccess.Endpoint lookup(String service,String descriptor){if(!active.get())return null;BinderAccess.Endpoint e=BinderAccess.connect(service,descriptor,this);record("endpoint",e.asJson());return e;}
    private JSONObject read(BinderAccess.Endpoint e,int code,boolean floating){
        if(!active.get()){JSONObject j=obj();put(j,"ok",false);return j;}return BinderAccess.read(e,code,floating);
    }
    private static boolean ok(JSONObject r){return r!=null&&r.optBoolean("ok")&&r.optLong("call_end_ns")-r.optLong("call_start_ns")<LiveModel.DYNAMIC_TTL_NS;}
    private static Double number(JSONObject r){Object x=r==null?null:r.opt("value");return ok(r)&&x instanceof Number?((Number)x).doubleValue():null;}
    private static boolean trueRead(JSONObject r){return ok(r)&&Boolean.TRUE.equals(r.opt("value"));}
    private void registerTemperature(){
        if(datc==null||datc.binder==null||!active.get())return;
        JSONObject before=read(datc,12,false);if(!trueRead(before)){record("temperature_registration_skipped",before);return;}
        datcListener=BinderAccess.datcCallback(this,datcActive);cookie=new Binder();datcActive.set(true);datcAttempted=true;
        JSONObject registration=BinderAccess.cacheSubscription(datc,1,datcListener,cookie),after=read(datc,12,false);
        datcTrusted=registration.optBoolean("ok")&&trueRead(after)&&active.get();
        JSONObject info=obj();put(info,"registration",registration);put(info,"ready_before",before);put(info,"ready_after",after);put(info,"trusted",datcTrusted);put(info,"conditional_OEM_status_request_possible",true);record("temperature_registration",info);
        if(!datcTrusted)removeTemperature();
    }
    private void removeTemperature(){
        datcActive.set(false);datcTrusted=false;model.temperatureReady(false,SystemClock.elapsedRealtimeNanos());temperatures.clear();
        if(datcAttempted&&datc!=null&&datc.binder!=null){JSONObject r=BinderAccess.cacheSubscription(datc,2,datcListener,cookie);record("temperature_removed",r);if(r.optBoolean("ok"))datcAttempted=false;}
    }
    private void drain(VerifiedGearConsumer gear){
        for(int i=0;i<64&&active.get();i++){Temperature t=temperatures.poll();if(t==null)break;if(datcTrusted)model.temperature(t.c,t.state,t.arrival);}
        if(gear!=null)for(int i=0;i<256&&active.get();i++)synchronized(canGate){
            if(!canConnected){frames.clear();break;}HscanFrameDecoder.Frame f=frames.poll();if(f==null)break;gear.onFrame(f);frameCount++;
        }
    }
    public void run(){
        VerifiedGearConsumer gear=null;
        try{
            log=new LiveLog(context);Profile profile=new Profile();JSONObject framework=profile.verifyFramework();JSONObject start=obj();put(start,"version","1.0.36");put(start,"uid",android.os.Process.myUid());put(start,"package",context.getPackageName());put(start,"build_matches",profile.matches);put(start,"framework",framework);record("start",start);
            if(!profile.matches||!framework.optBoolean("ok")){model.phase("현재 차량 소프트웨어 확인 필요");return;}
            if(!active.get())return;
            Map<String,Object> config=OemFeatureReadPlan.read(true);boolean gearAllowed=CanProfile.matches(context,config);JSONObject observed=new JSONObject(config);put(observed,"verified_gear_profile",gearAllowed);record("configuration",observed);
            bcm=lookup(ReadContract.BCM_SERVICE,ReadContract.BCM_DESCRIPTOR);hscan=lookup(ReadContract.HSCAN_SERVICE,ReadContract.HSCAN_DESCRIPTOR);datc=lookup(ReadContract.DATC_SERVICE,ReadContract.DATC_DESCRIPTOR);
            usm=lookup(ReadContract.USM_SERVICE,ReadContract.USM_DESCRIPTOR);
            registerTemperature();if(!active.get())return;
            if(gearAllowed){gear=new VerifiedGearConsumer(model);throttleProfileReady=true;can=SharedCanStream.subscribe("dashboard",new SharedCanStream.Sink(){
                public void frame(long connection,HscanFrameDecoder.Frame f){synchronized(canGate){if(!active.get())return;ThrottleTrace.frame(LiveClient.this,connection,f);canConnected=true;if(!frames.offer(f)){callbackDrops.incrementAndGet();canConnected=false;frames.clear();active.set(false);ThrottleTrace.stop(LiveClient.this,"dashboard_queue_overflow");model.stop();}}}
                public void lost(long connection,String why){synchronized(canGate){ThrottleTrace.stop(LiveClient.this,"stream_lost");canConnected=false;frames.clear();model.streamClosed();}}
            });}else model.phase("기어 구성 확인 필요");
            long lastAuxiliaryNs=-1,lastTireUnitNs=-1;JSONObject rpm=null,ready=null,unit=null,tireUnit=null;
            boolean referenceLogged=false;Double lastReference=null;
            while(active.get()){
                long at=SystemClock.elapsedRealtimeNanos();boolean auxiliaryUpdated=false;
                Double reference=brakeReferenceBar;
                if(!referenceLogged||!(lastReference==null?reference==null:lastReference.equals(reference))){
                    JSONObject info=obj();put(info,"brakeReferenceBar",reference);put(info,"source","user_reference_pressure");put(info,"actual_pedal_position",false);record("brake_reference_changed",info);referenceLogged=true;lastReference=reference;
                }
                if(lastTireUnitNs<0||at-lastTireUnitNs>=1000000000L){
                    tireUnit=read(usm,494,false);Double value=number(tireUnit);
                    model.tireUnit(value!=null&&value==Math.rint(value)?value.intValue():-1,SystemClock.elapsedRealtimeNanos());lastTireUnitNs=at;
                }
                drain(gear);
                JSONObject unitBefore=read(bcm,46,false),speed=read(bcm,47,true),unitAfter=read(bcm,46,false);
                Double u1=number(unitBefore),u2=number(unitAfter);
                boolean unitGood=u1!=null&&u1.equals(u2)&&(u1==0||u1==1);
                model.speed(unitGood?number(speed):null,SystemClock.elapsedRealtimeNanos());
                // Speed is read at20Hz; other services retain the previous10Hz budget.
                if(lastAuxiliaryNs<0||at-lastAuxiliaryNs>=100000000L){
                    rpm=active.get()?BinderAccess.rpmRead(hscan):null;model.rpm(number(rpm),SystemClock.elapsedRealtimeNanos());
                    ready=read(datc,12,false);unit=read(datc,3,false);Double unitValue=number(unit);
                    boolean validReady=datcTrusted&&trueRead(ready)&&unitValue!=null&&unitValue==1;
                    model.temperatureReady(validReady,SystemClock.elapsedRealtimeNanos());
                    if(datcAttempted&&!trueRead(ready))removeTemperature();
                    lastAuxiliaryNs=at;auxiliaryUpdated=true;
                }
                drain(gear);samples++;
                LiveModel.Snapshot snapshot=model.snapshot(SystemClock.elapsedRealtimeNanos());String label=snapshot.gear==null?"":snapshot.gear;
                if(auxiliaryUpdated&&ThrottleTrace.collecting()){
                    JSONObject info=obj();put(info,"snapshot_ns",snapshot.capturedNs);put(info,"speed_value",snapshot.speed);put(info,"rpm_value",snapshot.rpm);put(info,"gear",snapshot.gear);put(info,"gear_mode",snapshot.gearMode);
                    put(info,"speed_remaining_ms",snapshot.remainingMs[0]);put(info,"rpm_remaining_ms",snapshot.remainingMs[1]);put(info,"stream_live",snapshot.streamLive);put(info,"pedal_value",snapshot.pedal);put(info,"pedal_raw",snapshot.pedalRaw);
                    put(info,"rpm_read",rpm);put(info,"speed_read",speed);put(info,"unit_before",unitBefore);put(info,"unit_after",unitAfter);put(info,"source","nearby_cache_read_observation_not_ECU_timestamp");ThrottleTrace.reference(this,info);
                }
                if(at-lastDiagnosticNs>=1000000000L||!label.equals(lastGear)){
                    JSONObject info=displayLive(snapshot,reference);put(info,"samples",samples);put(info,"unit_before",unitBefore);put(info,"unit_after",unitAfter);put(info,"speed_read",speed);put(info,"rpm_read",rpm);put(info,"temperature_ready",ready);put(info,"temperature_unit",unit);put(info,"tire_unit_read",tireUnit);record("sample",info);lastDiagnosticNs=at;lastGear=label;
                }
                long pause=50-(SystemClock.elapsedRealtimeNanos()-at)/1000000L;if(pause>0)Thread.sleep(pause);
            }
        }catch(Throwable e){JSONObject error=obj();put(error,"class",e.getClass().getName());record("error",error);model.phase("차량 연결 확인 필요");}
        finally{
          try {
            synchronized(canGate){throttleProfileReady=false;active.set(false);ThrottleTrace.stop(this,"reader_closed");}datcActive.set(false);if(can!=null){can.close();record("shared_socket_end",SharedCanStream.stats());}
            removeTemperature();if(bcm!=null)bcm.close();if(hscan!=null)hscan.close();if(datc!=null)datc.close();if(usm!=null)usm.close();
            modeLatch.clear();model.streamClosed();if(gear!=null){JSONObject p=obj();put(p,"shared_reader",true);put(p,"frames_delivered_to_dashboard",frameCount);put(p,"selector_records",gear.selectorRecords);put(p,"current_records",gear.currentRecords);put(p,"thermal_records",gear.thermalRecords);put(p,"thermal_boundary_records",gear.thermalBoundaryRecords);put(p,"voltage_records",gear.voltageRecords);put(p,"intake_records",gear.intakeRecords);put(p,"pressure_records",gear.pressureRecords);put(p,"pedal_records",gear.pedalRecords);put(p,"steering_records",gear.steeringRecords);put(p,"esp12_records",gear.esp12Records);put(p,"callback_drops",callbackDrops.get());record("end",p);}
          } finally {try{if(log!=null)log.close();}finally{LEASE.set(false);}}
        }
    }
    synchronized AutoModeFeed.Observation modeObservation(){
        AutoModeFeed.Observation feed=AutoModeFeed.read(SystemClock.elapsedRealtimeNanos());
        boolean live=active.get()&&feed.healthy;
        if(live){modeLatch.generation(true);if(feed.revision>seenModeRevision){modeLatch.accept(feed.valid,feed.raw,feed.at);seenModeRevision=feed.revision;}hadLiveModeFeed=true;}
        else{modeLatch.clear();if(hadLiveModeFeed)seenModeRevision=Math.max(seenModeRevision,feed.revision);}
        return feed;
    }
    synchronized JSONObject uiPayload(LiveModel.Snapshot s,Double reference,int epoch,long wall){
        UiPayload.ModeState mode=uiMode();JSONObject packet=UiPayload.pack(s,reference,mode.mode,mode.live,mode.leaseMs,epoch,wall);
        put(packet,"b",mode.initial);put(packet,"m",mode.eventMs);return packet;
    }
    synchronized UiPayload.ModeState uiMode(){
        AutoModeFeed.Observation feed=modeObservation();boolean live=active.get()&&feed.healthy;
        return new UiPayload.ModeState(modeLatch.value(live),live,feed.remainingHealthMs,initialDisplay.observe(live,feed.at),!live||feed.initial||feed.at<0?-1:feed.at/1000000L);
    }
    synchronized JSONObject displayLive(LiveModel.Snapshot s,Double reference){
        AutoModeFeed.Observation feed=modeObservation();boolean live=active.get()&&feed.healthy;
        JSONObject j=display(s,reference);put(j,"driveModeInitialDefault",initialDisplay.observe(live,feed.at));put(j,"driveModeLive",live);put(j,"driveMode",modeLatch.value(live));put(j,"driveModeEventNs",!live||feed.initial?JSONObject.NULL:modeLatch.eventAt());put(j,"driveModeObservedStartNs",feed.at);put(j,"driveModeObservedEndNs",feed.observedEnd);put(j,"driveModeSource",!live||feed.at<0?"unknown":"gateway_periodic_fn7b");put(j,"driveModeStatus",live?"모드 신호 확인 중":"통신 대기");return j;
    }
    static JSONObject display(LiveModel.Snapshot s){return display(s,PressureRatio.DEFAULT_REFERENCE_BAR);}
    static JSONObject display(LiveModel.Snapshot s,Double reference){JSONObject j=obj();put(j,"source","v039");put(j,"speed",s.speed);put(j,"rpm",s.rpm);put(j,"outside",s.outside);put(j,"transmission",s.transmission);put(j,"coolant",s.coolant);put(j,"engineOil",s.engineOil);
        String[] labels={"transmission","coolant","engineOil"};
        for(int i=0;i<3;i++){put(j,labels[i]+"Raw",s.thermalRaw[i]<0?JSONObject.NULL:s.thermalRaw[i]);put(j,labels[i]+"AgeMs",s.thermalAgeMs[i]<0?JSONObject.NULL:s.thermalAgeMs[i]);}
        put(j,"voltage",s.voltage);put(j,"voltageRaw",s.voltageRaw);put(j,"voltageAgeMs",s.voltageAgeMs);put(j,"voltageState",s.voltageState);put(j,"voltageInvalid",s.voltageInvalid);put(j,"voltageError",s.voltageError);
        String[] wheels={"pressureFL","pressureFR","pressureRL","pressureRR"};for(int i=0;i<4;i++){put(j,wheels[i],s.pressures[i]);put(j,wheels[i]+"Raw",s.pressureRaw[i]);}
        put(j,"pressureAgeMs",s.pressureAgeMs);put(j,"tireUnitRaw",s.tireUnit);put(j,"pressureStatusRaw",s.pressureStatus);put(j,"pressureOrder","FL_FR_RL_RR_user_confirmed_20261031");put(j,"intake",JSONObject.NULL);put(j,"intakeRaw",s.intakeRaw);put(j,"intakeAgeMs",s.intakeAgeMs);put(j,"auxiliaryStatus",s.auxiliaryStatus);
        put(j,"pedal",s.pedal);put(j,"steering",s.steering);put(j,"pedalRaw",s.pedalRaw);put(j,"steeringRaw",s.steeringRaw);put(j,"steeringSignedRaw",s.steeringSignedRaw);put(j,"steeringStatusRaw",s.steeringStatusRaw);put(j,"pedalAgeMs",s.pedalAgeMs);put(j,"steeringAgeMs",s.steeringAgeMs);put(j,"drivingStatus",s.drivingStatus);
        put(j,"longitudinalG",s.chassis.longitudinalG);put(j,"lateralG",s.chassis.lateralG);put(j,"brakePressureBar",s.chassis.brakeBar);put(j,"longitudinalMps2",s.chassis.longitudinalMps2);put(j,"lateralMps2",s.chassis.lateralMps2);
        put(j,"esp12LongRaw",s.chassis.longitudinalRaw);put(j,"esp12LatRaw",s.chassis.lateralRaw);put(j,"esp12PressureRaw",s.chassis.pressureRaw);put(j,"esp12LongFlags",s.chassis.longitudinalFlags);put(j,"esp12LatFlags",s.chassis.lateralFlags);put(j,"esp12PressureFlags",s.chassis.pressureFlags);put(j,"esp12AgeMs",s.chassis.ageMs);put(j,"esp12Status",s.chassis.status);put(j,"esp12ReferenceOnly",true);put(j,"esp12CalibrationVerified",false);
        put(j,"brakeReferenceBar",PressureRatio.validReference(reference)?reference:null);put(j,"brakePressureRatioPercent",PressureRatio.percent(s.chassis.brakeBar,reference));put(j,"brakeRatioSource","user_reference_pressure");put(j,"brakeRatioIsPedalPosition",false);
        put(j,"gear",s.gear);put(j,"gearMode",s.gearMode);put(j,"status",s.status);put(j,"complete",s.complete);put(j,"streamLive",s.streamLive);put(j,"temperatureAgeMs",s.temperatureAgeMs);return j;}
}
