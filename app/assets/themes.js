(function(w){'use strict';
var catalog=[{"id":"original","name":"N 오리지널","caption":"현재 테마 · 아이스 블루","kind":"original","bg1":"#101d27","bg2":"#091016","panel":"#101f29","line":"#29404d","text":"#eaf3f8","muted":"#95afbf","accent":"#a5d9ed","track":"#263a47","radius":9},{"id":"arctic","name":"아크틱 화이트","caption":"포슬린 화이트 · 정제된 스틸 블루","kind":"ticks","bg1":"#ebeff2","bg2":"#ebeff2","panel":"#ffffff","line":"#d0d8df","text":"#1e2a35","muted":"#5f7080","accent":"#397b9b","track":"#dce4ea","radius":8,"weight":400},{"id":"pure-black","name":"블랙 퓨어","caption":"완전 검정 · 화이트 계기 · 블랙 아이스 패널","kind":"ticks","skin":"flat","bg1":"#000000","bg2":"#000000","panel":"#000000","line":"#20282e","text":"#f4f4f4","muted":"#999999","accent":"#eeeeee","track":"#232323","radius":4,"weight":400},{"id":"black-ice","name":"N 블랙 아이스","caption":"완전 검정 · 퍼포먼스 블루","kind":"segments","skin":"flat","bg1":"#000000","bg2":"#000000","panel":"#000000","line":"#20282e","text":"#f1f6fc","muted":"#9ba9bb","accent":"#aacae6","track":"#202934","radius":4,"weight":600},{"id":"carbon","name":"N 카본","caption":"매트 카본 · 선명한 레드","kind":"segments","bg1":"#0c0c0e","bg2":"#0c0c0e","panel":"#111113","line":"#30282b","text":"#fff7f7","muted":"#b8aaad","accent":"#ff1828","track":"#3c1820","radius":2,"texture":"#202024","weight":600}],svg=document.getElementById('dashboardRoot'),current=catalog[0],lastCount=-1,lastStage=-1,lastOn=null,rpmValue=0,stageValue=0,onValue=true,litValue=0;
var ns='http://www.w3.org/2000/svg',segment=document.createElementNS(ns,'path'),prefix=[''];
segment.setAttribute('fill','none');segment.setAttribute('data-live-segments','true');document.getElementById('rpmAspect').appendChild(segment);
function point(t){var a=Math.PI+t*Math.PI;return [245+160*Math.cos(a),255+160*Math.sin(a)];}
for(var i=0;i<32;i++){var a=point(i/32+.003),b=point((i+1)/32-.004);prefix.push(prefix[i]+'M'+a.join(' ')+' A160 160 0 0 1 '+b.join(' '));}
function paint(rpm,stage,on,lit){rpmValue=rpm;stageValue=stage;onValue=on;litValue=lit;if(current.kind!=='segments')return;
var count=Math.ceil(Math.min(6500,Math.max(0,rpm))/6500*32);if(count!==lastCount){segment.setAttribute('d',prefix[count]);lastCount=count;}
if(stage!==lastStage||on!==lastOn){segment.setAttribute('stroke',stage>=3&&!on?'#672832':stage>=2?'#f14b56':stage===1?'#e6b34d':current.accent);lastStage=stage;lastOn=on;}}
function apply(id){var t=null;for(var i=0;i<catalog.length;i++)if(catalog[i].id===id)t=catalog[i];if(!t)return false;
if(t===current&&document.documentElement.className==='theme-'+id)return true;current=t;lastCount=-1;lastStage=-1;lastOn=null;
document.documentElement.className='theme-'+id;document.getElementById('themePaletteStyle').setAttribute('href',id==='original'?'themes.css':'theme-styles/'+id+'.css');
document.getElementById('staticBackground').src='theme-backgrounds/'+id+'.png';
var arc=document.getElementById('useRpmArc');arc.style.visibility=t.kind==='segments'?'hidden':'';
segment.setAttribute('visibility',t.kind==='segments'?'visible':'hidden');segment.setAttribute('stroke-width',id==='carbon'?'14':'18');segment.setAttribute('d','');
paint(rpmValue,stageValue,onValue,litValue);if(w.GrandeurLive&&w.GrandeurLive.refreshTheme)w.GrandeurLive.refreshTheme();return true;}
w.NTheme={apply:apply,id:function(){return current.id;},accent:function(){return current.accent;},track:function(){return current.track;},paintRpm:paint};apply('original');
}(window));
