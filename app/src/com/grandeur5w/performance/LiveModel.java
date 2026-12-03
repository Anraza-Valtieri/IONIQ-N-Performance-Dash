package com.grandeur5w.performance;
/** Values, source identity and freshness. No Android/OEM/IO in this class. */
public final class LiveModel {
    public static final long DYNAMIC_TTL_NS=1500000000L;
    private Double speed,rpm,outside;
    private Double voltage,pedal,steering;
    private Esp12Candidate chassis;
    private long chassisAt=-1;
    public static final class ChassisSnapshot {
        public final Double longitudinalG,lateralG,brakeBar,longitudinalMps2,lateralMps2;
        public final int longitudinalRaw,lateralRaw,pressureRaw,longitudinalFlags,lateralFlags,pressureFlags;
        public final long ageMs;public final String status;
        ChassisSnapshot(Esp12Candidate c,long age,boolean live){
            ageMs=age;longitudinalRaw=c==null?-1:c.longitudinalRaw;lateralRaw=c==null?-1:c.lateralRaw;pressureRaw=c==null?-1:c.pressureRaw;
            longitudinalFlags=c==null?-1:c.longitudinalFlags();lateralFlags=c==null?-1:c.lateralFlags();pressureFlags=c==null?-1:c.pressureFlags();
            // Only the observed flag combination0 is displayed. It is not an OEM "normal" assertion.
            boolean lon=live&&c!=null&&!c.longitudinalBoundary&&longitudinalFlags==0;
            boolean lat=live&&c!=null&&!c.lateralBoundary&&lateralFlags==0;
            boolean pressure=live&&c!=null&&!c.pressureBoundary&&pressureFlags==0;
            longitudinalG=lon?c.longitudinalG:null;lateralG=lat?c.lateralG:null;brakeBar=pressure?c.pressureBar:null;
            longitudinalMps2=lon?c.longitudinalMps2:null;lateralMps2=lat?c.lateralMps2:null;
            status=!live?"ESP12 수신 대기":lon&&lat&&pressure?"ESP12 참고 수신 중":"ESP12 상태 확인 필요";
        }
    }
    private int pedalRaw=-1,steeringRaw=-1,steeringSignedRaw=0,steeringStatusRaw=-1;
    private long pedalAt=-1,steeringAt=-1;
    private int voltageRaw=-1,voltageState=-1,voltageInvalid=-1,voltageError=-1,intakeRaw=-1,tireUnit=-1,pressureStatus=-1;
    private long voltageAt=-1,intakeAt=-1,pressureAt=-1,tireUnitAt=-1;
    private final int[] pressureRaw={-1,-1,-1,-1};
    private final Double[] thermal=new Double[3];
    private final int[] thermalRaw={-1,-1,-1};
    private final long[] thermalAt={-1,-1,-1};
    private long speedAt=-1,rpmAt=-1,temperatureAt=-1,readyAt=-1,selectorAt=-1,currentAt=-1,streamAt=-1,manualSince=-1;
    private int selector=-1,current=-1;
    private boolean stream,temperatureTrusted,stopped;
    private String phase="V039 연결 확인 중";
    public static final class Snapshot {
        public final Double speed,rpm,outside,transmission,coolant,engineOil;public final int[] thermalRaw;public final long[] thermalAgeMs;public final String gear,gearMode,status;public final boolean complete,streamLive;public final long temperatureAgeMs;
        public final Double voltage;public final Double[] pressures;public final int voltageRaw,voltageState,voltageInvalid,voltageError,intakeRaw,tireUnit,pressureStatus;public final int[] pressureRaw;public final long voltageAgeMs,pressureAgeMs,intakeAgeMs;public final String auxiliaryStatus;
        public final Double pedal,steering;public final int pedalRaw,steeringRaw,steeringSignedRaw,steeringStatusRaw;public final long pedalAgeMs,steeringAgeMs;public final String drivingStatus;
        public final ChassisSnapshot chassis;
        public final long capturedNs;public final long[] remainingMs;
        Snapshot(Double s,Double r,Double t,String g,String m,String text,boolean all,boolean wire,long tempAge,Double[] values,int[] raw,long[] ages,Double volts,Double[] psi,int[] slots,int vr,int vs,int vi,int ve,int ir,int unit,int ps,long va,long pa,long ia,String aux,Double ped,Double steer,int pr,int sr,int ss,int statusRaw,long pat,long sat,String driving,ChassisSnapshot chassisValue,long observedAt,long[] leases){speed=s;rpm=r;outside=t;gear=g;gearMode=m;status=text;complete=all;streamLive=wire;temperatureAgeMs=tempAge;transmission=values[0];coolant=values[1];engineOil=values[2];thermalRaw=raw.clone();thermalAgeMs=ages.clone();voltage=volts;pressures=psi.clone();pressureRaw=slots.clone();voltageRaw=vr;voltageState=vs;voltageInvalid=vi;voltageError=ve;intakeRaw=ir;tireUnit=unit;pressureStatus=ps;voltageAgeMs=va;pressureAgeMs=pa;intakeAgeMs=ia;auxiliaryStatus=aux;pedal=ped;steering=steer;pedalRaw=pr;steeringRaw=sr;steeringSignedRaw=ss;steeringStatusRaw=statusRaw;pedalAgeMs=pat;steeringAgeMs=sat;drivingStatus=driving;chassis=chassisValue;capturedNs=observedAt;remainingMs=leases.clone();}
    }
    private static boolean finite(double x){return !Double.isNaN(x)&&!Double.isInfinite(x);}
    private static boolean fresh(long at,long now){return at>=0&&now>=at&&now-at<DYNAMIC_TTL_NS;}
    private static long remaining(long at,long now){return fresh(at,now)?(DYNAMIC_TTL_NS-(now-at))/1000000L:0;}
    public synchronized void phase(String text){phase=text;}
    public synchronized void speed(Double value,long at){speed=value!=null&&finite(value)&&value>=0&&value<=300?value:null;speedAt=at;}
    public synchronized void rpm(Double value,long at){rpm=value!=null&&finite(value)&&value>=0&&value<=8000?value:null;rpmAt=at;}
    public synchronized void stream(long at){if(stopped)return;stream=true;streamAt=at;}
    public synchronized void streamClosed(){chassis=null;chassisAt=-1;for(int i=0;i<3;i++){thermal[i]=null;thermalRaw[i]=-1;thermalAt[i]=-1;}pedal=steering=null;pedalRaw=steeringRaw=steeringStatusRaw=-1;steeringSignedRaw=0;pedalAt=steeringAt=-1;voltage=null;voltageRaw=voltageState=voltageInvalid=voltageError=intakeRaw=-1;voltageAt=intakeAt=pressureAt=-1;pressureStatus=-1;for(int i=0;i<4;i++)pressureRaw[i]=-1;stream=false;selector=-1;current=-1;selectorAt=-1;currentAt=-1;manualSince=-1;}
    public synchronized void selector(int value,long at){
        if(stopped)return;
        if(value==12&&selector!=12)manualSince=at;
        if(value!=12)manualSince=-1;
        selector=value;selectorAt=at;
    }
    public synchronized void current(int value,long at){if(stopped)return;current=value;currentAt=at;}
    public synchronized void temperatureReady(boolean trusted,long at){temperatureTrusted=trusted;readyAt=at;}
    public synchronized void temperature(float c,int state,long at){
        boolean valid=finite(c)&&c>-40&&c<=60&&state!=0&&state!=1&&state!=254&&state!=255;
        outside=valid?Double.valueOf(c):null;temperatureAt=at;
    }
    public synchronized void thermal(TemperatureCandidate c,long at){
        if(stopped||c==null)return;
        int i=c.functionCode==TemperatureCandidate.TRANSMISSION_FUNCTION?0:c.functionCode==TemperatureCandidate.COOLANT_FUNCTION?1:2;
        thermalRaw[i]=c.rawValue;thermalAt[i]=at;
        // Raw0/255 boundary meaning is unverified; retain raw diagnostics, hide numeric UI.
        thermal[i]=c.boundaryValue?null:Double.valueOf(c.convertedC);
    }
    public synchronized void auxiliary(IntakeVoltageCandidate c,long at){
        if(stopped||c==null)return;
        if(c.functionCode==IntakeVoltageCandidate.INTAKE_FUNCTION){intakeRaw=c.rawValue;intakeAt=at;return;}
        voltageAt=at;voltageRaw=c.rawValue;voltageState=c.stateBit;voltageInvalid=c.invalidBit;voltageError=c.errorBit;
        // State1 was observed with valid real values. Nonzero invalid/error and unknown boundaries are hidden conservatively.
        voltage=!c.boundaryValue&&c.invalidBit==0&&c.errorBit==0?c.candidate:null;
    }
    public synchronized void pressure(PressureCandidate c,long at){if(stopped||c==null)return;System.arraycopy(c.slots,0,pressureRaw,0,4);pressureStatus=c.header1;pressureAt=at;}
    public synchronized void chassis(Esp12Candidate c,long at){if(stopped||c==null)return;chassis=c;chassisAt=at;}
    public synchronized void tireUnit(int raw,long at){
        if(stopped)return;
        // Only raw0 has a real psi reference. A unit interruption requires a new pressure record.
        if(raw!=0||tireUnit!=0){pressureAt=-1;for(int i=0;i<4;i++)pressureRaw[i]=-1;}
        tireUnit=raw;tireUnitAt=at;
    }
    public synchronized void pedal(PedalThrottleCandidate c,long at){if(stopped||c==null)return;pedalRaw=c.rawValue;pedalAt=at;pedal=c.boundaryValue?null:c.candidate;}
    public synchronized void steering(SteeringCandidate c,long at){if(stopped||c==null)return;steeringRaw=c.rawValue;steeringSignedRaw=c.signedRaw;steeringStatusRaw=c.statusRaw;steeringAt=at;steering=c.boundaryValue?null:c.candidate;}
    private static long age(long at,long now){return at>=0&&now>=at?(now-at)/1000000L:-1;}
    public synchronized void stop(){stopped=true;speed=null;rpm=null;outside=null;streamClosed();phase="연결 종료";}
    public synchronized Snapshot snapshot(long now){
        Double s=!stopped&&fresh(speedAt,now)?speed:null;
        Double r=!stopped&&fresh(rpmAt,now)?rpm:null;
        // DATC is a change/cache callback: readiness refresh does not invent a new temperature arrival.
        Double t=!stopped&&temperatureTrusted&&fresh(readyAt,now)&&temperatureAt>=0&&now>=temperatureAt?outside:null;
        boolean wire=!stopped&&stream&&fresh(streamAt,now);String g=null,mode="기어 확인 중";
        if(wire&&fresh(selectorAt,now))switch(selector){
            case 0:g="P";mode="주차";break;case 7:g="R";mode="후진";break;case 6:g="N";mode="중립";break;
            case 5:g=current>=1&&current<=6&&fresh(currentAt,now)?"D"+current:"D";mode="자동";break;
            case 12:mode="수동";if(current>=1&&current<=6&&fresh(currentAt,now)&&currentAt>=manualSince)g=Integer.toString(current);break;
            default:break;
        }
        Double[] values=new Double[3];long[] ages=new long[3];
        for(int i=0;i<3;i++){values[i]=wire&&fresh(thermalAt[i],now)?thermal[i]:null;ages[i]=thermalAt[i]>=0&&now>=thermalAt[i]?(now-thermalAt[i])/1000000L:-1;}
        boolean basic=s!=null&&r!=null&&t!=null&&g!=null;
        boolean complete=basic&&values[0]!=null&&values[1]!=null&&values[2]!=null;
        String status=stopped?"연결 종료":complete?"실차 수신 중":basic?"온도 수신 확인 중":s!=null||r!=null?g==null?"기어 수신 확인 중":t==null?"외기온 수신 확인 중":"실차 수신 중":phase;
        Double volts=wire&&fresh(voltageAt,now)?voltage:null;Double[] psi=new Double[4];boolean allPressure=true;
        boolean unitGood=!stopped&&tireUnit==0&&fresh(tireUnitAt,now);
        for(int i=0;i<4;i++){psi[i]=wire&&unitGood&&pressureStatus==1&&fresh(pressureAt,now)&&pressureRaw[i]>0&&pressureRaw[i]<255?Double.valueOf(pressureRaw[i]):null;allPressure&=psi[i]!=null;}
        String aux=stopped?"연결 종료":volts!=null&&allPressure?"전압·공기압 수신 중":!unitGood?"공기압 단위 확인 필요":"전압·공기압 수신 대기";
        Double ped=wire&&fresh(pedalAt,now)?pedal:null,steer=wire&&fresh(steeringAt,now)?steering:null;
        String driving=stopped?"연결 종료":ped!=null&&steer!=null?"페달·조향각 수신 중":"페달·조향각 수신 대기";
        // Remaining display leases are conservative millisecond floors. They
        // add transport-age protection without changing stored values or units.
        long wireLease=wire?remaining(streamAt,now):0;
        long selectorLease=wire?Math.min(wireLease,remaining(selectorAt,now)):0;
        long gearLease=g==null?0:(selector==12||(selector==5&&g.length()>1))?Math.min(selectorLease,remaining(currentAt,now)):selectorLease;
        long[] leases={s==null?0:remaining(speedAt,now),r==null?0:remaining(rpmAt,now),t==null?0:remaining(readyAt,now),gearLease,selectorLease,wireLease,
            values[0]==null?0:Math.min(wireLease,remaining(thermalAt[0],now)),values[1]==null?0:Math.min(wireLease,remaining(thermalAt[1],now)),values[2]==null?0:Math.min(wireLease,remaining(thermalAt[2],now)),
            volts==null?0:Math.min(wireLease,remaining(voltageAt,now)),unitGood?Math.min(wireLease,Math.min(remaining(pressureAt,now),remaining(tireUnitAt,now))):0,
            ped==null?0:Math.min(wireLease,remaining(pedalAt,now)),steer==null?0:Math.min(wireLease,remaining(steeringAt,now)),Math.min(wireLease,remaining(chassisAt,now))};
        return new Snapshot(s,r,t,g,mode,status,complete,wire,age(temperatureAt,now),values,thermalRaw,ages,volts,psi,pressureRaw,voltageRaw,voltageState,voltageInvalid,voltageError,intakeRaw,tireUnit,pressureStatus,age(voltageAt,now),age(pressureAt,now),age(intakeAt,now),aux,ped,steer,pedalRaw,steeringRaw,steeringSignedRaw,steeringStatusRaw,age(pedalAt,now),age(steeringAt,now),driving,new ChassisSnapshot(chassis,age(chassisAt,now),wire&&fresh(chassisAt,now)),now,leases);
    }
}
