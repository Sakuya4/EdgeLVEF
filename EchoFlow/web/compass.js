// CollectorActivity offset instructions use the operator's display axes.
// Model labels are corrections already. Never mirror them with the ultrasound bitmap.
const slides={LEFT:[-32,0],RIGHT:[32,0],HEADWARD:[-21,-21],FOOTWARD:[21,21]}
function slideAngle(cue){
 const [x,y]=slides[cue]||[0,0]
 return Math.atan2(y,x)*180/Math.PI
}
// Probe body is anchored at the acoustic footprint (100,133).
globalThis.Compass={
 props:['cue','kind','ready'],
 computed:{
   flip(){return ['ROCK_LEFT','TILT_FORWARD','ROTATE_CCW'].includes(this.cue)?'translate(200 0) scale(-1 1)':''},
   angle(){return slideAngle(this.cue)}
 },
 template:`<svg viewBox="0 0 200 200" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="3" stroke-linejoin="round" stroke-linecap="round">
 <defs>
 <g id="probe">
 <path d="M100 50V39Q100 30 110 26" stroke="var(--dim)" stroke-width="5"/>
 <path d="M89 53Q100 46 111 53L115 91Q116 97 123 105V122H77V105Q84 97 85 91Z" stroke="var(--ink)" fill="var(--panel)"/>
 <path d="M77 122H123V130Q100 136 77 130Z" fill="currentColor"/>
 <path d="M93 70H107M93 78H107M93 86H107" opacity=".65"/>
 <circle cx="86" cy="112" r="4" fill="currentColor"/>
 </g></defs>
 <circle cx="100" cy="100" r="94" stroke="var(--line)" stroke-width="2"/>
 <circle cx="100" cy="100" r="85" stroke-dasharray="1 10.126" opacity=".38"/>
 <path v-for="n in 4" :transform="'rotate('+n*90+' 100 100)'" d="M100 6V15"/>
 <g v-if="kind==='slide'">
 <g :transform="'rotate('+angle+' 100 100)'"><g class="slideMotion">
 <g :transform="'rotate('+(-angle)+' 100 100)'"><rect x="77" y="84" width="46" height="32" rx="12" fill="var(--panel)" stroke="var(--ink)"/><circle cx="88" cy="100" r="4" fill="currentColor"/></g>
 <path d="M132 100H163M151 87L164 100 151 113" stroke-width="7"/></g></g>
 </g>
 <g v-else-if="kind==='turn'" :transform="flip">
 <path d="M51 123A54 54 0 1 1 149 123M146 106L148 125 166 118" stroke-width="6"/>
 <g class="turnMotion"><rect x="69" y="80" width="62" height="40" rx="15" stroke="var(--ink)" fill="var(--panel)"/><circle cx="82" cy="100" r="5" fill="currentColor"/><path d="M100 94V106M94 100H106"/></g>
 </g>
 <g v-else-if="kind==='tilt'||kind==='rock'" :transform="flip">
 <path d="M48 142H152" stroke="var(--dim)"/>
 <g :transform="kind==='tilt'?'translate(42 0) scale(.58 1)':''" opacity=".25"><use href="#probe"/></g>
 <g class="pivot"><g :transform="kind==='tilt'?'translate(42 0) scale(.58 1)':''"><use href="#probe"/></g></g>
 <path d="M120 40Q150 52 158 81M141 73L159 83 165 64" stroke-width="5"/>
 <circle cx="100" cy="136" r="5" fill="currentColor"/>
 </g>
 <g v-else-if="kind==='press'"><g class="pressMotion"><use href="#probe"/><path d="M56 75V119M46 108L56 120 66 108M144 75V119M134 108L144 120 154 108" stroke-width="5"/></g><path d="M46 149Q100 158 154 149"/></g>
 <g v-else><circle class="pulse" cx="100" cy="100" r="66" stroke-width="5"/>
 <path v-if="ready" d="M68 100L91 123 135 77" stroke-width="10"/>
 <path v-else-if="kind==='wait'" d="M87 80V120M113 80V120" stroke-width="10"/>
 <circle v-else cx="100" cy="100" r="13" fill="currentColor"/></g>
 </svg>`
}

// Supine, viewed from above. Patient left is screen right, independent of image mirroring.
globalThis.ChestGuide={
 props:['cue','kind'],
 computed:{
  motion(){
   if(slides[this.cue])return [...slides[this.cue],0]
   return ({
   TILT_FORWARD:[0,0,-26],TILT_BACKWARD:[0,0,26],
   ROCK_LEFT:[0,0,-29],ROCK_RIGHT:[0,0,29],ROTATE_CW:[0,0,55],ROTATE_CCW:[0,0,-55]
  })[this.cue]||[0,0,0]},
  startOffset(){
   if(slides[this.cue]){const [x,y]=slides[this.cue];return [-Math.round(x*0.55),-Math.round(y*0.55)]}
   return [0,0]
  },
  vector(){const [x,y,r]=this.motion;const [sx,sy]=this.startOffset;return {'--sx':sx+'px','--sy':sy+'px','--dx':(x+sx)+'px','--dy':(y+sy)+'px','--angle':r+'deg'}},
  angle(){return slideAngle(this.cue)},
  reverse(){return ['ROTATE_CCW','ROCK_LEFT','TILT_FORWARD'].includes(this.cue)}
 },
 template:`<svg class="chest" viewBox="0 0 240 216" :style="vector" role="img" aria-label="病人仰躺，從上方俯視。病人左側在畫面右邊。">
 <defs>
 <linearGradient id="skin" x2="0" y2="1"><stop stop-color="#b3c6d6"/><stop offset="1" stop-color="#68849e"/></linearGradient>
 <linearGradient id="handle"><stop stop-color="#a6b8c7"/><stop offset=".5" stop-color="#fff"/><stop offset="1" stop-color="#9db5c9"/></linearGradient>
 <g id="ribs" stroke="#e0ebf2" fill="none" stroke-width="4" stroke-linecap="round">
 <path d="M114 86Q91 69 73 83M113 99Q87 77 72 101M113 111Q84 89 71 118M113 124Q80 100 71 135M113 137Q86 116 73 149M113 149Q85 131 77 162"/>
 </g>
 </defs>
 <rect x="22" y="6" width="196" height="204" rx="25" fill="var(--bg)" stroke="var(--line)"/>
 <rect x="60" y="10" width="120" height="53" rx="16" fill="var(--button)" stroke="var(--line)"/>
 <g fill="url(#skin)" stroke="#526d85" stroke-width="1.5">
 <path d="M105 45V58Q97 65 67 69Q42 72 41 104L33 191Q34 207 51 201L63 128L77 203H163L177 128L189 201Q206 207 207 191L199 104Q198 72 173 69Q143 65 135 58V45Z"/>
 <ellipse cx="120" cy="35" rx="22" ry="26"/>
 <path d="M100 33Q115 27 117 18Q124 28 140 32Q143 8 120 8Q97 8 100 33" fill="#415b74"/>
 <path d="M108 36l7 1m10 0 7-1m-16 13h8" fill="none"/>
 </g>
 <g opacity=".6"><use href="#ribs"/><use href="#ribs" transform="translate(240 0) scale(-1 1)"/>
 <path d="M120 81V148" stroke="#f0f6fc" stroke-width="8" stroke-linecap="round"/></g>
 <path d="M69 170Q120 179 171 170L177 204H63Z" fill="#42668a" stroke="#83abc9"/>
 <g fill="var(--ink)" text-anchor="middle" font-size="15" font-weight="600">
 <text x="52" y="46">病人右</text><text x="188" y="46">病人左</text></g>
 <g transform="translate(133 115)">
 <circle r="11" fill="none" stroke="var(--emerald)" stroke-width="2" stroke-dasharray="3 3" opacity=".85"/>
 <circle r="3" fill="var(--emerald)" opacity=".9"/>
 <g v-if="kind==='slide'" :transform="'rotate('+angle+')'" stroke-linejoin="round" stroke-linecap="round">
 <path v-for="(c,i) in ['#102237','currentColor']" d="M12 0H46M36 -9L46 0 36 9" fill="none" :stroke="c" :stroke-width="i?5:9"/></g>
 <g v-if="kind==='turn'||kind==='rock'||kind==='tilt'" :transform="reverse?'scale(-1 1)':''">
 <path v-for="(c,i) in ['#102237','currentColor']" d="M-28 -37Q16 -67 37 -16L24 -21M37 -16L41 -30" :stroke="c" :stroke-width="i?4:8" stroke-linecap="round" stroke-linejoin="round" fill="none"/></g>
 <g class="handpiece">
 <ellipse rx="18" ry="9" fill="#12283d" stroke="currentColor" stroke-width="3"/>
 <g :transform="kind==='tilt'?'scale(.62 1)':kind==='turn'?'rotate(-35)':'rotate(0)'">
 <g class="shaft" stroke="#102237" stroke-width="2">
 <path d="M0 -41Q-12 -59 6 -65" fill="none" stroke-width="4"/>
 <path d="M-9 -40Q0 -47 9 -40L10 -18L15 -10V0Q0 7 -15 0V-10L-10 -18Z" fill="url(#handle)"/>
 <rect x="-14" y="-11" width="28" height="8" rx="3" fill="#203e58"/>
 <circle cx="-9" cy="-7" r="3" stroke="none" fill="#ffb32c"/>
 </g></g></g>
 <circle v-if="kind==='ready'||kind==='press'" class="contact" r="23" stroke="currentColor" stroke-width="4" fill="none"/>
 </g></svg>`
}
