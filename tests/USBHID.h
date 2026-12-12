#pragma once
#include <bits/stdc++.h>
#define HID_ITF_PROTOCOL_NONE 0
#define HID_REPORT_ID_MOUSE 2
#define TUD_HID_REPORT_DESC_MOUSE(...) 0
bool USB=true,fail=false;
uint32_t millis(){return 1;}
void delay(unsigned){}
struct USBHIDDevice{virtual uint16_t _onGetDescriptor(uint8_t*)=0;};
struct USBHID{
 USBHID(int){}
 void addDevice(void*,size_t){}
 void begin(){}
 bool ready(){return true;}
 bool SendReport(int id,const void* bytes,size_t n,int){
 assert(n==5 && id==2);
 auto b=(const int8_t*)bytes;
 printf("[%d,%d,%d,%d,%d] ",b[0],b[1],b[2],b[3],b[4]);
 return !fail;
 }
};
struct {void print(const char*){}} Console;
struct {void sendTXT(int,uint8_t*s,size_t n){std::cout.write((char*)s,n)<<std::endl;}} webSocket;
enum WStype_t {WStype_DISCONNECTED,WStype_BIN,WStype_CONNECTED,WStype_TEXT};
const char*g_ssid="test";
struct String: std::string{
 using std::string::string;
 bool equals(const char*s){return *this==s;}
};
struct USBHIDGamepad{
 bool send(int x,int y,int z,int rz,int,int,int,int b){
 printf("[%d,%d,%d,%d,%d] ",x,y,z,rz,b);return true;
 }
};
