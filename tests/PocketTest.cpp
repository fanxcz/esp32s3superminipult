#include "../firmware/esp32_hid/PocketDisk.h"
#include <cassert>
#include <cstdio>
#include <random>
static uint8_t flashData[131072];
static bool interruptHeader;
struct Mem {
 bool read(unsigned at,void *b,unsigned n){assert(at+n<=sizeof flashData);memcpy(b,flashData+at,n);return true;}
 bool erase(unsigned at){assert(at+4096<=sizeof flashData);memset(flashData+at,255,4096);return true;}
 bool write(unsigned at,const void *b,unsigned n){if(interruptHeader&&n==16)return false;assert(at+n<=sizeof flashData);memcpy(flashData+at,b,n);return true;}
};
int main(){
 PocketDisk<Mem> d;
 assert(!d.mount({}));assert(!flashData[0]);
 memset(flashData,255,sizeof flashData);
 assert(d.mount({}));
 uint8_t expected[196*512],readback[sizeof expected],buf[1024];
 assert(d.io(0,0,expected,sizeof expected,false)==sizeof expected);
 assert(expected[510]==85 && expected[511]==170 && expected[19]==196 && expected[512]==248);
 auto f=fopen("pult.img","wb");fwrite(expected,1,sizeof expected,f);fclose(f);
 std::mt19937 rng(777);
 for(int i=0;i<1000;i++){
    unsigned at=rng()%(sizeof expected-1024),len=1+rng()%1024;
    for(auto &b:buf)b=rng();
    assert(d.io(at/512,at%512,buf,len,true)==(int)len);
    memcpy(expected+at,buf,len);
    if(i%20==0)assert(d.mount({}));
 }
 interruptHeader=true;assert(d.io(0,0,buf,512,true)==-1);
 PocketDisk<Mem> reboot;
 assert(reboot.mount({}));assert(reboot.io(0,0,readback,sizeof expected,false)==sizeof expected);
 assert(!memcmp(expected,readback,sizeof expected));
 assert(reboot.io(196,0,buf,1,true)<0);
 puts("PASS: unknown data preserved, FAT12 header, 1000 writes, 50 remounts, interrupted publish, bounds");
}
