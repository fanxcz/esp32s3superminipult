#pragma once
#include <bits/stdc++.h>
#define HID_ITF_PROTOCOL_NONE 0
#define HID_REPORT_ID_MOUSE 2
#define TUD_HID_REPORT_DESC_MOUSE(...) 0
bool USB=true,fail=false;
uint32_t testMillis=1;
uint32_t millis(){return testMillis;}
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
 String(const std::string& value):std::string(value){}
 bool equals(const char*s){return *this==s;}
 bool startsWith(const char*s) const{return rfind(s,0)==0;}
 String substring(size_t start) const{return substr(start);}
 int toInt() const{return atoi(c_str());}
 void toUpperCase(){for(char& c:*this)c=static_cast<char>(toupper(static_cast<unsigned char>(c)));}
};
enum : uint8_t {
 KEY_LEFT_CTRL=128, KEY_LEFT_SHIFT, KEY_LEFT_ALT, KEY_LEFT_GUI, KEY_RETURN, KEY_ESC,
 KEY_TAB, KEY_BACKSPACE, KEY_DELETE, KEY_INSERT, KEY_HOME, KEY_END, KEY_PAGE_UP,
 KEY_PAGE_DOWN, KEY_UP_ARROW, KEY_DOWN_ARROW, KEY_LEFT_ARROW, KEY_RIGHT_ARROW,
 KEY_CAPS_LOCK, KEY_PRINT_SCREEN, KEY_SCROLL_LOCK, KEY_PAUSE, KEY_KP_0, KEY_KP_1,
 KEY_KP_DOT, KEY_KP_ENTER, KEY_KP_PLUS, KEY_KP_MINUS, KEY_NUM_LOCK, KEY_MENU,
 KEY_F1, KEY_F13=192
};
size_t testStrlcpy(char* dst,const char* src,size_t size){
 snprintf(dst,size,"%s",src);
 return strlen(src);
}
struct {
 void press(uint8_t key){printf("[1,%u] ",static_cast<unsigned>(key));}
 void release(uint8_t key){printf("[0,%u] ",static_cast<unsigned>(key));}
 void releaseAll(){printf("[0] ");}
} Keyboard;
struct USBHIDGamepad{
 bool send(int x,int y,int z,int rz,int,int,int,int b){
 printf("[%d,%d,%d,%d,%d] ",x,y,z,rz,b);return !fail;
 }
};
