(function(root){
  'use strict';
  var initialDefaultShown=false;
  var epoch=-1,last=-1,rpmReading=null,shiftPaintStage=-1,shiftLit=-1,shiftOn=null,shiftStage=-1,phaseAt=0,brakeReference=null,guideAngle=null;
  var gValid=null,gLongitudinal=0,gLateral=0;
  var wheelKeys=['pressureFL','pressureFR','pressureRL','pressureRR'];
  var guidePaths=['useGuideBand','useGuideLeft','useGuideRight','useGuideCross'];
  var RPM_LIMIT=6500,WARM_RPM=4500,RED_RPM=6000,FLASH_RPM=6200;
  var nodes={},texts={},attrs={};
  var freshFrame=null,frameProbePending=false,frameProbeId=0,previousFrameProbe=null;
  function profileFrame(){
    var previous=previousFrameProbe;
    if(!frameProbePending&&root.requestAnimationFrame){
      frameProbePending=true;var id=++frameProbeId,start=now();
      root.requestAnimationFrame(function(){previousFrameProbe={id:id,callback_delay_ms:Math.max(0,now()-start)};frameProbePending=false;});
    }
    return {id:previous?previous.id:null,callback_delay_ms:previous?previous.callback_delay_ms:null,mode:texts.driveModeLabel||null,mode_event_elapsed_ms:freshFrame&&finite(freshFrame.modeEventMs,0,9007199254740991)?freshFrame.modeEventMs:null};
  }
  var packetFields=['speed','rpm','outside','transmission','coolant','engineOil','voltage','gear','gearMode','pressureFL','pressureFR','pressureRL','pressureRR','tireUnitRaw','pedal','pedalRaw','steering','steeringRaw','steeringAgeMs','longitudinalG','lateralG','brakePressureBar','longitudinalMps2','lateralMps2','esp12LongRaw','esp12LatRaw','esp12PressureRaw','esp12LongFlags','esp12LatFlags','esp12PressureFlags','esp12AgeMs','esp12ReferenceOnly','esp12CalibrationVerified','brakeReferenceBar','brakePressureRatioPercent','brakeRatioSource','brakeRatioIsPedalPosition','streamLive','driveMode','driveModeLive'];
  function receive(packet){
    var at=now(),transit=Date.now()-packet.t;
    if(!finite(packet.e,0,2147483647)||packet.e%1!==0||packet.e<epoch||!finite(packet.t,0,9007199254740991)||!finite(transit,0,250)||!Array.isArray(packet.d)||packet.d.length!==packetFields.length||!Array.isArray(packet.l)||packet.l.length!==15)return false;
    for(var i=0;i<15;i++)if(!finite(packet.l[i],0,i===14?2000:1500))return false;
    if(typeof packet.d[39]!=='boolean')return false;
    var data={source:'v039',epoch:packet.e};for(var k=0;k<packetFields.length;k++)data[packetFields[k]]=packet.d[k];
    data.driveModeInitialDefault=packet.b===true;
    var frame={data:data,leases:packet.l.slice(),at:at-transit,last:at,mask:-1,modeEventMs:packet.m};
    var result=expireFrame(frame,at,true);if(result)freshFrame=frame;return result;
  }
  function expireFrame(frame,at,refresh){
    if(at<frame.last||at<frame.at){freshFrame=null;last=-1;reset();return false;}frame.last=at;
    var age=at-frame.at,mask=0;for(var i=0;i<15;i++)if(age>=frame.leases[i])mask|=1<<i;
    if(!refresh&&mask===frame.mask)return true;frame.mask=mask;
    var data={};for(var key in frame.data)if(Object.prototype.hasOwnProperty.call(frame.data,key))data[key]=frame.data[key];
    function expired(i){return (mask&(1<<i))!==0;}
    if(expired(0))data.speed=null;if(expired(1))data.rpm=null;if(expired(2))data.outside=null;
    if(expired(3))data.gear=!expired(4)&&!expired(5)&&/^D[1-6]$/.test(data.gear)?'D':null;if(expired(4))data.gearMode='기어 확인 중';if(expired(5))data.streamLive=false;
    if(expired(6))data.transmission=null;if(expired(7))data.coolant=null;if(expired(8))data.engineOil=null;if(expired(9))data.voltage=null;
    if(expired(10)){data.pressureFL=data.pressureFR=data.pressureRL=data.pressureRR=null;data.tireUnitRaw=-1;}
    if(expired(11))data.pedal=null;if(expired(12))data.steering=null;
    if(expired(13)){data.longitudinalG=data.lateralG=data.brakePressureBar=data.longitudinalMps2=data.lateralMps2=null;}
    if(expired(14)){data.driveModeLive=false;data.driveMode=null;}if(age>=1500)data.driveModeInitialDefault=false;
    if(typeof data.steeringAgeMs==='number'&&data.steeringAgeMs>=0)data.steeringAgeMs+=age;
    if(typeof data.esp12AgeMs==='number'&&data.esp12AgeMs>=0)data.esp12AgeMs+=age;
    return renderReading(data,refresh);
  }
  var useText={speed:'useSpeed',rpm:'useRpm',gear:'useGear',gearMode:'useGearMode',shiftHint:'useShiftHint',outside:'useOutside',transmission:'useTransmission',coolant:'useCoolant',engineOil:'useEngineOil',steeringMode:'useSteeringMode',pedal:'usePedal',steering:'useSteering',longitudinalG:'useLongG',lateralG:'useLatG',longitudinalMps:'useLongMps',lateralMps:'useLatMps',brakePressureBar:'useBrakeBar',pressureFL:'usePressureFL',pressureFR:'usePressureFR',pressureRL:'usePressureRL',pressureRR:'usePressureRR'};
  function el(id){return nodes[id]||(nodes[id]=document.getElementById(id));}
  function text(id,value){id=useText[id]||id;value=String(value);if(texts[id]!==value){el(id).textContent=value;texts[id]=value;}}
  function attr(id,key,value){value=String(value);var saved=attrs[id]||(attrs[id]={});if(saved[key]!==value){el(id).setAttribute(key,value);saved[key]=value;}}
  var viewportScale=-1,viewportInfo=null;
  function fitDashboard(){
    var svg=el('dashboardRoot');if(!svg||!svg.getBoundingClientRect||!document.querySelectorAll)return null;
    var box=svg.getBoundingClientRect(),sx=box.width/1600,sy=box.height/600,s=sy/sx;
    if(!isFinite(s)||s<=0||!isFinite(sx)||sx<=0)return null;
    var glyph=Math.min(1,s/.85);viewportInfo={width:box.width,height:box.height,verticalScale:s,glyphScale:glyph};
    if(Math.abs(viewportScale-s)<.000001)return viewportInfo;viewportScale=s;
    function n(value){return Math.abs(value)<.0000005?'0':value.toFixed(6);}
    function uniform(id,x){attr(id,'transform','translate('+x+' 0) scale('+n(s)+' 1) translate('+(-x)+' 0)');}
    uniform('rpmAspect',245);uniform('useLeds',245);uniform('gAspect',672);uniform('carAspect',1372);uniform('batteryAspect',689);uniform('settingsGearAspect',1534);
    attr('rpmMinLabel','x',n(245+(80-245)*s));attr('rpmMaxLabel','x',n(245+(409-245)*s));
    var texts=document.querySelectorAll('text');for(var i=0;i<texts.length;i++){
      var node=texts[i],x=parseFloat(node.getAttribute('x'))||0,y=parseFloat(node.getAttribute('y'))||0;
      node.setAttribute('transform','matrix('+n(glyph)+' 0 0 '+n(glyph/s)+' '+n(x*(1-glyph))+' '+n(y*(1-glyph/s))+')');
    }
    attr('brandMark','transform','matrix('+n(glyph)+' 0 0 '+n(glyph/s)+' '+n(28*(1-glyph))+' '+n(41*(1-glyph/s))+')');
    return viewportInfo;
  }
  function paintMode(label){text('driveModeLabel',label);attr('driveModeLabel','class','small '+(label==='SPORT'?'modeSport':label==='ECO'?'modeEco':label==='COMFORT'?'modeComfort':'muted'));}
  function paintSteeringMode(mode){text('steeringMode',mode==='SPORT'?'SPORT':mode==='ECO'||mode==='COMFORT'?'comfort':'—');attr('useSteeringMode','class','reading useSteeringMode '+(mode==='SPORT'?'modeSport':mode==='ECO'||mode==='COMFORT'?'modeComfort':'muted'));}
  function rpmOffset(value){attr('useRpmArc','stroke-dashoffset',String(value*160/220));}
  function now(){return root.performance&&root.performance.now?root.performance.now():Date.now();}
  function finite(value,min,max){return typeof value==='number'&&isFinite(value)&&value>=min&&value<=max;}
  // These instruments use nonnegative integers below 10,000. Preserve en-US
  // grouping without entering the locale formatter for six values every tick.
  function number(value,min,max){
    if(!finite(value,min,max))return '—';
    var n=Math.round(value);if(n===0&&1/n<0)return '-0';
    return n<1000?String(n):Math.floor(n/1000)+','+('00'+n%1000).slice(-3);
  }
  function thermal(value,min,max){return finite(value,min,max)?(value%1===0?value.toFixed(0):value%0.5===0?value.toFixed(1):value.toFixed(2)):'—';}
  function signedFixed(value,digits){var n=Math.abs(value).toFixed(digits);return Number(n)===0?n:(value<0?'−':'+')+n;}
  // Display-only shift cue; phase is driven by real RPM, never by a repeated snapshot.
  function paintShift(){
    var rpm=rpmReading===null?0:rpmReading,stage=rpm>=RPM_LIMIT?4:rpm>=FLASH_RPM?3:rpm>=RED_RPM?2:rpm>=WARM_RPM?1:0;
    var at=now();if(stage!==shiftStage){shiftStage=stage;phaseAt=at;}
    var flashing=stage>=3,on=!flashing||Math.floor(Math.max(0,at-phaseAt)/(stage===4?1000/6:250))%2===0;
    var lit=rpm<1000?0:Math.min(16,Math.floor((rpm-1000)*15/(FLASH_RPM-1000))+1);
    if(root.NTheme)root.NTheme.paintRpm(rpm,stage,on,lit);
    if(stage===shiftPaintStage&&lit===shiftLit&&on===shiftOn)return;
    shiftPaintStage=stage;shiftLit=lit;shiftOn=on;
    attr('useRpmArc','class','arc useArc'+(stage>=2?' rpmRed':stage===1?' rpmWarm':'')+(flashing&&!on?' rpmDim':''));
    attr('useRpm','class','reading useRpm'+(stage>=2?' rpmRedText':stage===1?' rpmWarmText':''));
    attr('useShiftHint','opacity',on?'1':'0.22');text('shiftHint',flashing?'SHIFT':'');
    for(var i=0;i<16;i++){var color=stage>=2?'#f14b56':stage===1?'#e6b34d':i>=13?'#f14b56':i>=10?'#e6b34d':(root.NTheme?root.NTheme.accent():'#a5d9ed');attr('useLed'+i,'fill',i<lit?(flashing&&!on?'#672832':color):'none');}
  }
  function paintGMeter(longitudinal,lateral,valid){
    if(!valid){if(gValid===false)return;gValid=false;attr('useGCursor','visibility','hidden');attr('useGVector','visibility','hidden');attr('useGCursor','transform','translate(672 520)');return;}
    if(gValid===true&&longitudinal===gLongitudinal&&lateral===gLateral&&
        (longitudinal!==0||1/longitudinal===1/gLongitudinal)&&(lateral!==0||1/lateral===1/gLateral))return;
    gValid=true;gLongitudinal=longitudinal;gLateral=lateral;
    // Reaction display: acceleration rear/down; left turn right. Numeric source signs stay intact.
    var x=lateral,y=longitudinal,length=Math.sqrt(x*x+y*y),divisor=Math.max(0.75,length),ux=672+52*x/divisor,uy=520+52*y/divisor;
    var px=ux.toFixed(3),py=uy.toFixed(3);
    attr('useGCursor','visibility','visible');attr('useGCursor','transform','translate('+px+' '+py+')');
    attr('useGVector','visibility','visible');attr('useGVector','x2',px);attr('useGVector','y2',py);
  }
  function renderChassis(data){
    var contract=data.esp12ReferenceOnly===true&&data.esp12CalibrationVerified===false&&data.streamLive===true&&finite(data.esp12AgeMs,0,1499);
    var lon=contract&&finite(data.longitudinalG,-1.044,1.044)&&finite(data.esp12LongRaw,1,2046)&&data.esp12LongFlags===0;
    var lat=contract&&finite(data.lateralG,-1.044,1.044)&&finite(data.esp12LatRaw,1,2046)&&data.esp12LatFlags===0;
    var pressure=contract&&finite(data.brakePressureBar,0,409.401)&&finite(data.esp12PressureRaw,0,4094)&&data.esp12PressureFlags===0;
    var brakeLights=pressure&&data.brakePressureBar>=1;attr('useBrakeLights','visibility',brakeLights?'visible':'hidden');attr('useBrakeLights','aria-label',brakeLights?'브레이크 압력 1 bar 이상':'브레이크 표시 꺼짐');
    text('longitudinalG',lon?signedFixed(data.longitudinalG,2):'—');text('lateralG',lat?signedFixed(data.lateralG,2):'—');text('brakePressureBar',pressure?data.brakePressureBar.toFixed(1):'—');
    text('longitudinalMps',lon&&finite(data.longitudinalMps2,-10.22,10.23)?signedFixed(data.longitudinalMps2,2)+' m/s²':'');
    text('lateralMps',lat&&finite(data.lateralMps2,-10.22,10.23)?signedFixed(data.lateralMps2,2)+' m/s²':'');
    paintGMeter(data.longitudinalG,data.lateralG,lon&&lat);
    if(Object.prototype.hasOwnProperty.call(data,'brakeReferenceBar'))brakeReference=finite(data.brakeReferenceBar,.1,409.4)?data.brakeReferenceBar:null;
    var ratio=data.brakePressureRatioPercent,ratioValid=pressure&&brakeReference!==null&&data.brakeRatioSource==='user_reference_pressure'&&data.brakeRatioIsPedalPosition===false&&finite(ratio,0,409401)&&Math.abs(ratio-data.brakePressureBar/brakeReference*100)<.0001;
    attr('useBrakeRatioBar','width',ratioValid?String(240*Math.min(ratio/100,1)):'0');
  }
  // Uncalibrated screen-space schematic, not a vehicle trajectory or clearance aid.
  function paintSteeringGuide(data,validSteering){
    var visible=validSteering&&data.streamLive===true&&finite(data.steeringAgeMs,0,1499)&&typeof data.gear==='string'&&/^(P|N|D[1-6]?|[1-6])$/.test(data.gear);
    attr('useSteeringGuide','visibility',visible?'visible':'hidden');
    if(!visible){guideAngle=null;for(var i=0;i<4;i++)attr(guidePaths[i],'d','');return;}
    if(guideAngle===data.steering)return;guideAngle=data.steering;
    // Twice the former small-angle response; 96px cap and source steering number are unchanged.
    var bend=-96*Math.max(-1,Math.min(1,data.steering/270));
    function n(x){return x.toFixed(3);}
    function rail(x){return 'M '+n(x)+' 360 C '+n(x)+' 300 '+n(x+bend*.35)+' 235 '+n(x+bend)+' 180';}
    attr('useGuideLeft','d',rail(1342));attr('useGuideRight','d',rail(1402));
    attr('useGuideBand','d',rail(1342)+' L '+n(1402+bend)+' 180 C '+n(1402+bend*.35)+' 235 1402 300 1402 360 Z');
    var cross='';for(var k=1;k<=3;k++){var t=k/4,u=1-t,x=bend*(3*u*t*t*.35+t*t*t),y=u*u*u*360+3*u*u*t*300+3*u*t*t*235+t*t*t*180;cross+='M '+n(1342+x)+' '+n(y)+' L '+n(1402+x)+' '+n(y)+' ';}
    attr('useGuideCross','d',cross);
  }
  function renderDriving(data){
    var pedal=finite(data.pedal,0,100)&&data.pedalRaw!==255; text('pedal',pedal?data.pedal.toFixed(1):'—');attr('usePedalBar','width',pedal?String(240*data.pedal/100):'0');
    var steering=finite(data.steering,-3276.71,3276.61)&&data.steeringRaw!==32767&&data.steeringRaw!==32768;
    text('steering',steering?(data.steering>0?'−':data.steering<0?'+':'')+Math.abs(data.steering).toFixed(1):'—');paintSteeringGuide(data,steering);
  }
  function reset(){
    initialDefaultShown=false;paintMode('모드 확인 중');renderDriving({});renderChassis({});text('voltage','—');paintSteeringMode(null);
    for(var w=0;w<4;w++)text(wheelKeys[w],'—');
    text('speed','—');text('rpm','—');text('outside','—');text('transmission','—');text('coolant','—');text('engineOil','—');text('gear','—');text('gearMode','기어 확인 중');
    rpmOffset(691.151);rpmReading=null;shiftPaintStage=-1;paintShift();
  }
  for(var i=0;i<16;i++){
    var led=document.createElementNS('http://www.w3.org/2000/svg','rect');led.setAttribute('id','useLed'+i);led.setAttribute('x',String(89+i*19));led.setAttribute('y','306');led.setAttribute('width','12');led.setAttribute('height','6');led.setAttribute('rx','2');led.setAttribute('fill','#263a47');el('useLeds').appendChild(led);
  }
  function renderReading(data,refresh){
      if(!data||data.source!=='v039'){reset();return false;}
      if(typeof data.epoch!=='number'||data.epoch<epoch)return false;
      if(data.epoch>epoch){epoch=data.epoch;reset();}
      var modeLive=data.driveModeLive===true||(data.driveModeLive===undefined&&data.streamLive===true&&finite(data.speed,0,300));
      var mode=modeLive&&/^(ECO|COMFORT|SPORT)$/.test(data.driveMode)?data.driveMode:null;
      initialDefaultShown=!mode&&data.driveModeInitialDefault===true;var displayMode=mode||(initialDefaultShown?'COMFORT':null);
      paintMode(displayMode||'모드 확인 중');paintSteeringMode(displayMode);
      if(refresh)last=now();text('speed',number(data.speed,0,300));text('rpm',number(data.rpm,0,8000));
      var validTemp=finite(data.outside,-40,60)&&data.outside>-40;text('outside',validTemp?(data.outside%1===0?data.outside.toFixed(0):data.outside.toFixed(1)):'—');
      text('transmission',thermal(data.transmission,-39,214));text('coolant',thermal(data.coolant,-47.25,142.5));text('engineOil',thermal(data.engineOil,-39.25,150.5));
      var validGear=typeof data.gear==='string'&&/^(P|R|N|D[1-6]?|[1-6])$/.test(data.gear);var shownGear=validGear?data.gear:'—';if(validGear&&/^D[1-6]?$/.test(data.gear)&&displayMode==='SPORT')shownGear='S'+data.gear.substring(1);text('gear',shownGear);text('gearMode',typeof data.gearMode==='string'?data.gearMode:'기어 확인 중');
      text('voltage',finite(data.voltage,6,22.383)?data.voltage.toFixed(2):'—');
      for(var w=0;w<4;w++)text(wheelKeys[w],data.tireUnitRaw===0?number(data[wheelKeys[w]],1,254):'—');
      renderDriving(data);renderChassis(data);rpmReading=finite(data.rpm,0,8000)?data.rpm:null;rpmOffset(691.151*(1-Math.min(rpmReading===null?0:rpmReading,RPM_LIMIT)/RPM_LIMIT));paintShift();return true;
    
  }
  function openMenu(){root.location.href='nperf://settings';}
  function goBack(){root.location.href='nperf://back';}
  el('backButton').addEventListener('click',goBack,false);
  el('backButton').addEventListener('keydown',function(e){if(e.keyCode===13||e.keyCode===32){e.preventDefault();goBack();}},false);
  el('menuButton').addEventListener('click',openMenu,false);
  el('menuButton').addEventListener('keydown',function(e){if(e.keyCode===13||e.keyCode===32){e.preventDefault();openMenu();}},false);
  root.GrandeurLive={
    // Keep the existing native SPORT entry point; this app now has exactly one page.
    showUsePage:function(){return true;},
    refreshTheme:function(){shiftPaintStage=-1;paintShift();},
    resizeViewport:fitDashboard,
    traceState:function(){var n=el('driveModeLabel');return {label:n?n.textContent:null,epoch:epoch,mode_event_ms:freshFrame?freshFrame.modeEventMs:null,mode_live:freshFrame?freshFrame.data.driveModeLive:null,initial_default:initialDefaultShown,lease_mask:freshFrame?freshFrame.mask:null};},
    profileFrame:profileFrame,
    render:function(data){if(data&&data.v===13)return receive(data);if(data&&data.source==='v039'&&(!finite(data.epoch,0,2147483647)||data.epoch%1!==0||data.epoch<epoch))return false;freshFrame=null;return renderReading(data,true);},
    clear:function(){last=-1;freshFrame=null;reset();}
  };
  reset();if(root.addEventListener)root.addEventListener('resize',fitDashboard,false);fitDashboard();root.setInterval(function(){var at=now();if(!freshFrame&&last>=0&&(at<last||at-last>=1800)){last=-1;reset();}else{if(freshFrame)expireFrame(freshFrame,at,false);paintShift();}},50);
}(window));

(function(w){'use strict';
var button=document.getElementById('soundPowerButton'),settings=document.getElementById('soundSettingsButton'),label=document.getElementById('soundPowerLabel'),status=document.getElementById('soundStatus'),indicator=document.getElementById('soundIndicator'),thumb=document.getElementById('soundToggleThumb'),enabled=false,switchOn=false,switchRight=false,last='';
function activate(el,fn){el.addEventListener('click',fn,false);el.addEventListener('keydown',function(e){if(e.keyCode===13||e.keyCode===32){e.preventDefault();fn();}},false);}
activate(button,function(){if(enabled)w.location.href='nperf://sound-power';});activate(settings,function(){w.location.href='nperf://sound-settings';});
w.NSound={state:function(value,ready,message){
var text=value==='on'?'ON':value==='off'?'OFF':value==='preparing'||value==='pending'?'…':'—';
var detail=value==='preparing'?'사운드 준비 중':value==='pending'?'변경 중':value==='unavailable'?(message||'연결 대기'):'';
var key=value+'|'+ready+'|'+detail;if(key===last)return;last=key;enabled=!!ready;
if(value!=='pending'){switchOn=value==='on';switchRight=switchOn||value==='preparing';}
button.setAttribute('aria-checked',switchOn?'true':'false');button.setAttribute('aria-busy',value==='pending'||value==='preparing'?'true':'false');thumb.setAttribute('cx',switchRight?'1026':'978');label.setAttribute('x',switchRight?'981':'1023');
button.setAttribute('class',value==='on'?'soundOn':'');button.setAttribute('aria-disabled',enabled?'false':'true');button.setAttribute('aria-label','액티브 사운드 '+(value==='on'||value==='preparing'?'끄기':'켜기'));
indicator.setAttribute('class',value==='on'?'soundIndicatorOn':value==='off'?'soundIndicatorOff':value==='preparing'||value==='pending'?'soundIndicatorLoading':'');indicator.setAttribute('aria-label',value==='on'?'사운드 켜짐':value==='off'?'사운드 꺼짐':value==='preparing'||value==='pending'?'사운드 변경 중':'사운드 상태 확인 중');
label.textContent=text;status.textContent=detail;
}};
}(window));
