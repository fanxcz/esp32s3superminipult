'use strict';
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const page=fs.readFileSync('firmware/native/main/page.html','utf8');
const model=page.split('// PULT_PROFILE_MODEL_BEGIN')[1].split('// PULT_PROFILE_MODEL_END')[0];
const context=vm.createContext({assert});
vm.runInContext(model+`
const p=validateProfile({name:'Test',buttons:[{label:'A',code:4,mod:0}]});
assert.equal(p.buttons[0].code,4);
for(const invalid of [
 {name:'Bad',buttons:[{label:'A',code:116,mod:0}]},
 {name:'Bad',buttons:[{label:'A',code:4,mod:16}]},
 {name:'Bad',buttons:[{label:'A',code:4,mod:0,script:'x'}]},
 {name:'Bad',buttons:Array.from({length:13},()=>({label:'A',code:4,mod:0}))},
 {name:'Bad',buttons:[{label:'A',code:4.2,mod:0}]}
])assert.throws(()=>validateProfile(invalid));
const base=defaultGame();
assert.equal(JSON.stringify(mapGame([-127,127,0,1],0x8001,base)),JSON.stringify([129,127,0,1,1,128]));
base.deadzone=20;base.invert[1]=true;[base.map[0],base.map[15]]=[base.map[15],base.map[0]];
assert.equal(JSON.stringify(mapGame([10,127,-127,0],1,validateGame(base))),JSON.stringify([0,129,129,0,0,128]));
base.map[0]=base.map[1];
assert.throws(()=>validateGame(base));
`,context);
console.log('Panel validation and gamepad mapping passed');
