const native=!!window.Echo
const scenes={home:'定位頁',move:'移動與停穩',reverse:'反向確認',stale:'提示過期',ready:'PLAX 就緒',measure:'量測中',low:'低值 35%',mid:'中段 45%',normal:'正常範例 60%'}
const initial=()=>({angle:-1,change:0,moving:false,latency:null,inference:null,targetDeg:null,visProg:null,quality:null,smoothQuality:0,battery:null,temp:null,condition:'',colorMap:[],scan:false,imu:false,source:'',message:'',cue:'',ready:false,recording:false,result:'',frozen:false,
 mode:native?'':'B_MODE',values:{},limits:{},draft:{},presets:[],roi:[64,10,192,60],stats:'',elapsed:0,plain:false,waiting:false})
let waitTimer,animation,pendingCue,simulation,demoZero=0
function start(cues){
 const vm=Vue.createApp({
 components:{Compass:globalThis.Compass,ChestGuide:globalThis.ChestGuide},
 data:()=>({...initial(),native,cues,scenes,playing:false,slow:false,playError:false,voice:false,voiceError:'',light:!native&&localStorage.theme==='light',
 modes:{B_MODE:'B 模式',COLOR_MODE:'彩色血流',POWER_MODE:'能量都卜勒'}}),
 computed:{
  announcement(){
   if(!this.scan||!this.voice||this.plain||this.frozen||this.mode!=='B_MODE')return ''
   if(this.recording)return '量測中，請保持穩定'
   if(this.moving)return ''
   if(this.ready)return '保持位置，請確認切面'
   if(this.cue==='REVERSAL'||this.cue==='UNCERTAIN')return '請停穩，等待確認'
   if(!this.hint)return ''
   if(this.cue==='HOLD')return '保持位置'
   return this.hint[1]+'，'+(this.kind==='tilt'?this.hint[2]:'小幅調整後停穩')
  },
  flow(){return ['COLOR_MODE','POWER_MODE'].includes(this.mode)},
  visible(){return {preset:'預設模式',depth:'深度',gain:'增益',...(this.flow?{cfmGain:'血流增益',scale:'速度刻度 PRF',baseline:'血流基線',wall:'壁濾波器',reject:'雜訊抑制',steer:'偏轉角度',map:'血流色圖'}:{})}},
  validRoi(){
   const [x,y,r,b]=this.roi
   return this.roi.every(Number.isInteger)&&x>=0&&x<r&&r<=255&&y>=0&&y<b&&b<=this.values.depth
  },
  fused(){return this.imu&&this.angle>=0&&this.source.includes('IMU')},
  hint(){return this.cues[this.cue]},
  notice(){
   if(this.moving)return '偵測到變化，請停穩探頭'
   if(this.cue==='REVERSAL')return '方向改變，暫停並等待確認'
   if(this.cue==='CHECKING')return '正在確認方向，請保持位置'
   return this.message||'等待探頭影像'
  },
  kind(){
   if(this.ready)return 'ready'
   return {TILT:'tilt',ROCK:'rock',ROTATE:'turn',MOVE:'press',HOLD:'hold',UNCERTAIN:'wait'}[this.cue.split('_')[0]]||'slide'
  },
  category(){return {slide:'平移 · 操作者視角',tilt:'傾斜 · 側視',rock:'搖擺 · 正視',turn:'旋轉 · 俯視',press:'加壓 · 正視',ready:'保持位置',hold:'穩定確認中',wait:'方向未定'}[this.kind]},
  ef(){return parseFloat(this.result.replace(',','.'))},
  band(){const n=Math.round(this.ef);return n<=40?0:n<50?1:2},
  isAngular(){return ['tilt','rock','turn'].includes(this.kind)},
  posLabel(){
   if(!this.hint||this.cue==='UNCERTAIN')return ''
   return this.ready?'目前已對準 PLAX':(this.hint[3]||'')
  },
  quantLabel(){
   if(['HOLD','UNCERTAIN'].includes(this.cue)||this.ready)return ''
   if(this.isAngular && this.targetDeg!==null && this.targetDeg>0){
    const d=Math.round(this.targetDeg)
    const tier=d<10?'小幅':d<20?'中幅':'大幅'
    return `參考幅度：${tier}（約 ${d}°）`
   }
   if(this.kind==='slide' && this.visProg!==null){
    return this.visProg>=0.7?'參考幅度：微調（< 0.5 cm）':this.visProg>=0.35?'參考幅度：中幅（約 1 cm）':'參考幅度：大幅（約 1–2 cm）'
   }
   return this.isAngular?'參考幅度：先轉約 10°–15° 後停穩':'參考幅度：小幅移動後停穩'
  },
  qualityPct(){
   if(this.ready)return 98
   if(this.quality!==null)return Math.max(0,Math.min(100,Math.round(this.quality<=1?this.quality*100:this.quality)))
   if(this.visProg!==null)return Math.max(0,Math.min(100,Math.round(this.visProg*100)))
   return null
  },
  qualityTier(){
   const q=this.smoothQuality
   return q>=80?'good':q>=45?'mid':'low'
  },
  colorBarStyle(){
   if(!this.colorMap||!this.colorMap.length)return null
   return {background:`linear-gradient(90deg, ${this.colorMap.join(',')})`}
  }
 },
 watch:{
  announcement(text){
   if(native){Echo.send('speak:'+text);return}
   window.speechSynthesis?.cancel()
   if(!text)return
   if(!window.speechSynthesis){window.voiceUnavailable();return}
   const utterance=new SpeechSynthesisUtterance(text)
   utterance.lang='zh-TW'
   utterance.onerror=e=>{if(!['canceled','interrupted'].includes(e.error))window.voiceUnavailable()}
   speechSynthesis.speak(utterance)
  }
 },
 methods:{
  referenceToggle(event){
   const video=this.$refs.cine
   if(!video)return
   if(!event.target.open){video.pause();return}
   if(!video.hasAttribute('src')){
    this.playError=false
    video.src='data:video/mp4;base64,'+document.getElementById('holdClip').textContent.trim()
   }
   this.playReference()
  },
  playReference(){
   const video=this.$refs.cine
   if(!video.paused){video.pause();return}
   video.muted=true
   video.playbackRate=this.slow?0.5:1
   video.play().catch(e=>{if(e.name==='NotSupportedError')this.playError=true})
  },
  theme(){
   this.light=!this.light
   const bg=this.light?'#edf2f7':'#080d14'
   document.documentElement.style.colorScheme=this.light?'light':'dark'
   document.querySelector('meta[name="theme-color"]')?.setAttribute('content',bg)
   if(native) Echo.send(this.light?'light':'dark')
   else localStorage.theme=this.light?'light':'dark'
  },
  receive(s){
   // Freeze, cancellation and stream loss take priority over the temporary pause.
   if(!s.cue || s.frozen || s.recording){
    clearTimeout(waitTimer)
    pendingCue=null
    this.waiting=false
   }else if(this.waiting){
    pendingCue={cue:s.cue,ready:!!s.ready}
    s={...s,cue:'UNCERTAIN',ready:false}
   }else if(s.cue==='UNCERTAIN'&&this.cue!==s.cue){
    this.waiting=true
    pendingCue=null
    waitTimer=setTimeout(()=>{
     this.waiting=false
     if(pendingCue)Object.assign(this,pendingCue)
     pendingCue=null
    },500)
   }
   Object.assign(this,s)
   if(this.qualityPct!==null){
    this.smoothQuality=this.smoothQuality?Math.round(this.smoothQuality*0.65+this.qualityPct*0.35):this.qualityPct
   }
  },
  setValue(key,value){
   delete this.draft[key]
   this.send('set:'+key+':'+value)
  },
  send(action){
   if(native)return Echo.send(action)
   if(action==='zero'){demoZero=performance.now();this.angle=0;return}
   if(action==='imu')return this.sensor(!this.imu)
   if(action==='exit')return this.demo('home')
   if(action==='freeze'){clearTimeout(waitTimer);pendingCue=null;this.waiting=false;this.frozen=!this.frozen;this.message=this.frozen?'影像已凍結':'模擬掃描中';this.ready=false;this.cue='';return}
   const [cmd,key,v]=action.split(':')
   if(['mode','set','roi'].includes(cmd)){
    clearTimeout(waitTimer);pendingCue=null;this.waiting=false
    if(cmd==='mode'){this.mode=key;this.colorMap=key==='COLOR_MODE'?['#1040a0','#2880e0','#111820','#e05828','#f5d042']:key==='POWER_MODE'?['#180c08','#8c2810','#e06818','#ffe870']:[]}
    if(cmd==='set')this.values[key]=Number(v)
    this.cue='';this.ready=false;this.result=''
    this.message=cmd==='roi'?'已模擬套用取樣框':'模擬掃描中'
    return
   }
   this.demo(action==='measure'?'measure':'RIGHT')
  },
  sensor(on){
   if(!this.scan)this.demo('HEADWARD')
   this.imu=on
   this.angle=on?0:-1
   this.source=on?'影像＋IMU':'純影像'
  },
  demo(key){
   if(native)return
   try{const h=key==='home'?'':'#scene='+encodeURIComponent(key);history.replaceState(null,'',location.pathname+h)}catch{}
   clearInterval(simulation)
   cancelAnimationFrame(animation)
   clearTimeout(waitTimer)
   const imu=this.imu
   Object.assign(this,initial(),{scan:key!=='home',battery:86,temp:32,values:{depth:160,gain:52,preset:1,cfmGain:45,scale:5,baseline:0,wall:2,reject:1,steer:0,map:1},
    limits:{depth:[40,240,10],gain:[0,100,1],preset:[0,3,1],cfmGain:[0,100,1],scale:[1,10,1],baseline:[-5,5,1],wall:[0,5,1],reject:[0,5,1],steer:[-10,10,5],map:[0,4,1]},
    stats:'模擬電量 86% · 32 °C'})
   if(!this.scan)return
   this.sensor(imu)
   const origin=demoZero=performance.now()
   this.latency=168
   this.inference=142
   simulation=setInterval(()=>{
    if(this.frozen||this.mode!=='B_MODE')return
    const t=(performance.now()-origin)/1000
    const tgt=this.targetDeg||18
    this.angle=this.imu?Math.abs(Math.sin((performance.now()-demoZero)/1450))*tgt:-1
    this.change=2.5+2*Math.sin(t*2)
    if(key==='move'){
     this.moving=t%6<2
     this.change=this.moving?13:2
     this.cue=this.moving?'':t%6<3?'CHECKING':'LEFT'
    }
   },100)
   if(key==='reverse')this.cue='REVERSAL'
   else if(key==='stale')this.message='提示已過期，請停穩等待'
   else if(this.cues[key]){
    const simDeg={TILT_FORWARD:12,TILT_BACKWARD:15,ROCK_LEFT:15,ROCK_RIGHT:18,ROTATE_CW:22,ROTATE_CCW:20}[key]||null
    const simProg={LEFT:0.58,RIGHT:0.74,HEADWARD:0.32,FOOTWARD:0.62,MOVE_TOWARD:0.42,TILT_FORWARD:0.66,TILT_BACKWARD:0.54,ROCK_LEFT:0.64,ROCK_RIGHT:0.56,ROTATE_CW:0.48,ROTATE_CCW:0.52,HOLD:0.88}[key]??0.60
    this.smoothQuality=Math.round(simProg*100)
    this.receive({cue:key,targetDeg:simDeg,visProg:simProg,quality:simProg})
   }
   else if(key==='ready'){this.smoothQuality=98;Object.assign(this,{cue:'HOLD',ready:true,visProg:0.98,quality:0.98})}
   else if(key==='plain')Object.assign(this,{plain:true,cue:'LEFT'})
   else if(key==='freeze')Object.assign(this,{frozen:true,message:'影像已凍結'})
   else if(key==='measure'){
    this.recording=true
    const t=performance.now()
    const step=now=>{
     this.elapsed=Math.min(5500,Math.max(0,now-t))
     if(this.elapsed<5500)animation=requestAnimationFrame(step)
     else this.demo('normal')
    }
    animation=requestAnimationFrame(step)
   }else Object.assign(this,{result:{low:'35%',mid:'45%',normal:'60%'}[key],message:'已恢復自動引導'})
  }
 }
 }).mount('#app')
 if(!native){
  const bg=vm.light?'#edf2f7':'#080d14'
  document.documentElement.style.colorScheme=vm.light?'light':'dark'
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content',bg)
  const initScene=new URLSearchParams(location.hash.replace(/^#/,'')).get('scene')
  if(initScene && (scenes[initScene]||cues[initScene])) vm.demo(initScene)
 }
 window.update=s=>vm.receive(s)
 window.motionUpdate=(angle,change,moving)=>Object.assign(vm,{angle,change,moving})
 window.voiceUnavailable=()=>{vm.voice=false;vm.voiceError='語音不可用，請確認中文語音已安裝'}
 window.addEventListener('pagehide',()=>{if(!native)window.speechSynthesis?.cancel()})
}
start(globalThis.protocol)
