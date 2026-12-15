from pathlib import Path
import argparse, tempfile, subprocess, json, shutil, sys
parser = argparse.ArgumentParser()
parser.add_argument("source", nargs="?", type=Path)
parser.add_argument("--npp", help="Path to compiler; test generated policy instead of C++ fallback")
args = parser.parse_args()
here=Path(__file__).resolve().parent
src=here.parent/'firmware/esp32_hid'
s=(args.source or src/'esp32_hid.ino').read_text(encoding='utf-8')
def part(a,b):return s[s.index(a):s.index(b,s.index(a))]
code='#include "RelativeMouse.h"\n#include "MouseCommands.h"\nRelativeMouse Mouse;\n'
code+='#include <atomic>\n'
code+=part('USBHIDGamepad Game;', 'USBHIDConsumerControl Consumer;')
code+=part('static char wsReply[','static void replyClear')+'static void replyClear(){wsReplyLen=0;wsReply[0]=0;}\n'
code+='#define strlcpy testStrlcpy\n'
code+=part('static bool keyByName','static void tapHid')
code+=part('static bool parseCombo','static uint32_t lastPointerInput')
code+=part('static uint32_t lastPointerInput','  if      (strcmp(line, "PING")')
code+=part('  else if (strcmp(line, "PRESS")','  else if (!strcmp(line, "PANIC"))').replace('  else if', '  if', 1)+'}\n'
code+=part('static const char *jsonKey','// ---------------------------------------------------------------- BLE')
code+='static void tickGamepad(){\n'+part('  if (gameLive && PultPolicy::releaseDue','\n')+'\n}\n'
code+='''
int main(){
 unlocked[1]=true;
 std::string line;
 while(getline(std::cin,line)){
 if(line=="#watchdog"){
   testMillis=gameTime+700;
   tickGamepad();
   fail=true;
   testMillis++;
   tickGamepad();
   assert(gameLive && releasePending);
   fail=false;
   testMillis+=49;
   tickGamepad();
   testMillis++;
   tickGamepad();
   assert(!gameLive && !releasePending);
   puts("watchdog");
   continue;
 }
 if(line[0]=='!'){pinCode=String("12345678"); unlocked[1]=false;continue;}
 if(line[0]=='@'){
   uint8_t bytes[7];
   for(int i=0;i<7;i++)bytes[i]=std::stoi(line.substr(i*2+1,2),nullptr,16);
   webSocketEvent(1,WStype_BIN,bytes,7);continue;
 }
 fail=line.find("failUSB")!=std::string::npos;
 webSocketEvent(1,WStype_TEXT,(uint8_t*)line.data(),line.size());
 }
}
'''
cases=[]
def check(cmd,*reports,reply='ok'):
 name,*args=cmd.split()
 cases.append((json.dumps(dict(id=len(cases)+1,cmd=name,args=args,failUSB=True) if reply!='ok' else dict(id=len(cases)+1,cmd=name,args=args),separators=(',',':')),list(reports),reply))
def r(x=0,y=0,b=0,w=0):return [b,x,y,w,0]
for x,y in [(20,0),(0,-20),(-20,0),(0,20),(11,-9)]:check(f'move {x} {y}',r(x,y))
check('move 254 -2',r(127,-1),r(127,-1))
for k,b in zip('lrmbf',[1,2,4,8,16]):
 check('click '+k,r(b=b),r())
 check('dclick '+k,r(b=b),r(),r(b=b),r())
 check('down '+k,r(b=b))
 check('move 7 -3',r(7,-3,b))
 check('up '+k,r())
for w in (-3,2):check('scroll '+str(w),r(w=w))
check('drag 24 -12 l',r(b=1),*([r(2,-1,1)]*12),r())
check('move_smooth 20 0 4',*([r(5)]*4))
check('move 2 0',r(2),reply='err: usb mouse report')
check('pan -3',[0,0,0,0,-3])
check('press CTRL+C',[1,128],[1,99],[0,99],[0,128])
check('keydown SHIFT',[1,129])
check('keyup SHIFT',[0,129])
check('release',[0])
for axis in range(4):
 report=[0]*5
 report[axis]=37 if axis%2==0 else -53
 check('game '+' '.join(map(str,report)),report)
check('game 64 -30 0 0 0',[64,-30,0,0,0])
check('game -127 0 70 -45 9',[-127,0,70,-45,9])
check('game 0 0 0 0 0',[0,0,0,0,0])
for mask in [1,2,8,16,64,128,1024,2048,256,512,8192,16384]:
 check('game 0 0 0 0 '+str(mask),[0,0,0,0,mask])
 check('game 0 0 0 0 0',[0,0,0,0,0])
with tempfile.TemporaryDirectory() as d:
 subprocess.run(['javac','-d',d,str(next((here.parent/'apk').rglob('MotionPacket.java'))),str(here/'Packets.java')],check=True)
 pairs=[(20,0),(0,-24),(-50,30),(1,1),(0,42)]
 packets=subprocess.check_output(['java','-cp',d,'com.esp.pult.Packets',*[f'{x},{y}' for x,y in pairs]],text=True).splitlines()
 exe=d+'/check'
 includes = src
 objects = []
 if args.npp:
  includes = Path(d)/'firmware'
  shutil.copytree(src, includes)
  (includes/'FirmwareMode.h').write_text('#pragma once\n#define PULT_NPP_FIRMWARE 1\n')
  policy = Path(d)/'policy.c'
  policy.write_bytes(subprocess.check_output([args.npp, 'emit-embedded-c', str(here.parent/'firmware/npp/full.npp')]))
  obj = Path(d)/'policy.o'
  subprocess.run(['cc','-std=c11','-Wall','-Wextra','-Werror','-c',str(policy),'-o',str(obj)],check=True)
  objects = ['-x','none',str(obj)]
 subprocess.run(['g++','-std=c++17','-I'+str(here),'-I'+str(includes),'-x','c++','-',*objects,'-o',exe],input=code,text=True,check=True)
 lines=subprocess.check_output([exe],input=''.join(c[0]+'\n' for c in cases),text=True).splitlines()
 assert len(lines)==len(cases)
 active=json.dumps(dict(id=1,cmd='game',args=['64','-30','0','0','1']))
 watchdog=subprocess.check_output([exe],input=active+'\n#watchdog\n',text=True).splitlines()
 # No early neutral report; exactly one failed attempt and one successful retry.
 assert watchdog[1]=='[0,0,0,0,0] [0,0,0,0,0] watchdog', watchdog
 print("WATCHDOG PASS: releases all axes and buttons and retries a failed report")
 data=''.join('@'+packet+'\n' for packet in packets)
 result=subprocess.check_output([exe],input=data,text=True).splitlines()
 assert len(result)==len(pairs)
 for idx,((x,y),line) in enumerate(zip(pairs,result)):
  prefix,body=line.split('{',1)
  assert json.loads(prefix)==r(x,y) and json.loads('{'+body)==dict(id=(65533+idx)%65536,reply="ok")
  print("BINARY PASS",packets[idx],line)
 blocked='!\n@'+packets[0]+'\n'+cases[0][0]+'\n'+json.dumps(dict(cmd='auth',id=99,args=['12345678']))+'\n@'+packets[0]+'\n'
 auth=subprocess.check_output([exe],input=blocked,text=True).splitlines()
 assert len(auth)==3 and 'err: PIN' in auth[0] and 'ok' in auth[1] and auth[2]==result[0]
 print("PIN PASS")
 bad=0
 for i,((msg,reports,reply),line) in enumerate(zip(cases,lines)):
  prefix,body=line.split('{',1)
  data=json.loads('{'+body)
  ok=data['id']==i+1 and data['reply'].strip()==reply and [json.loads(a) for a in prefix.split()]==reports
  bad+=not ok
  print('PASS' if ok else 'FAIL',msg,line)
 print(len(cases)-bad,'/',len(cases),'passed')
 sys.exit(bool(bad))
