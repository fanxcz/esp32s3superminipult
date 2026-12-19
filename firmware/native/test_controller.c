#include <assert.h>
#include <stdbool.h>
#include <stdint.h>
#include <string.h>
uint64_t npp_fw_native_handle(bool, bool, uint64_t, bool);
bool npp_fw_native_release_due(uint64_t);
uint64_t npp_fw_native_pulse_ms(void);
uint64_t npp_fw_native_capabilities(bool,bool,bool,bool);
uint64_t npp_fw_native_file_allowed(bool,bool,bool,uint64_t);
uint64_t npp_fw_native_ota_admit(bool,bool,uint64_t,uint64_t);
static uint8_t frame[8];
static uint64_t report, payload, calls, reads;
static bool pulse, ok = true;
uint64_t npp_hal_native_byte(uint64_t index) { ++reads; return index < 8 ? frame[index] : 256; }
bool npp_hal_native_emit(uint64_t r, uint64_t p, bool hold) {
    report = r; payload = p; pulse = hold; ++calls; return ok;
}
bool npp_hal_native_neutral(void) { report = 0; payload = 0; ++calls; return ok; }
static uint64_t run(const uint8_t *input) { memcpy(frame, input, 8); return npp_fw_native_handle(true,true,8,true); }
int main(void) {
    const uint8_t move[] = {6,1,0,129,127,0,0,0};
    assert(run(move)==200 && report==2 && payload==UINT64_C(0x7f8100) && !pulse);
    assert(npp_fw_native_handle(false,true,8,true)==403);
    assert(npp_fw_native_handle(true,false,8,true)==403);
    assert(npp_fw_native_handle(true,true,7,true)==400);
    assert(npp_fw_native_handle(true,true,8,false)==409);
    assert(calls==1);
    const uint8_t game[] = {6,2,129,127,0,1,0x34,0x12};
    assert(run(game)==200 && report==3 && payload==UINT64_C(0x123401007f81) && !pulse);
    const uint8_t key[] = {6,3,2,4,0,0,0,0};
    assert(run(key)==200 && report==1 && payload==UINT64_C(0x40002) && pulse);
    const uint8_t click[] = {6,5,1,0,0,0,0,0};
    assert(run(click)==200 && report==2 && payload==1 && pulse);
    const uint8_t volume[] = {6,6,233,0,0,0,0,0};
    assert(run(volume)==200 && report==4 && payload==233 && pulse);
    const uint8_t unknown[] = {6,6,255,0,0,0,0,0};
    assert(run(unknown)==400);
    const uint8_t neutral[] = {6,4,0,0,0,0,0,0};
    assert(run(neutral)==200 && report==0);
    uint8_t bad[][8] = {{5,1,0,0,0,0,0,0},{6,0,0,0,0,0,0,0},{6,1,32,0,0,0,0,0},{6,1,0,128,0,0,0,0},{6,1,0,0,0,0,0,1},{6,2,128,0,0,0,0,0},{6,3,0,3,0,0,0,0},{6,3,0,4,1,0,0,0},{6,4,1,0,0,0,0,0},{6,5,0,0,0,0,0,0}};
    uint64_t before=calls;
    for(unsigned i=0;i<sizeof(bad)/sizeof(*bad);++i) assert(run(bad[i])==400);
    assert(calls==before);
    for (unsigned opcode = 0; opcode <= 255; ++opcode) {
        if (opcode >= 1 && opcode <= 6) continue;
        const uint8_t invalid[] = {6,opcode,0,0,0,0,0,0};
        reads = 0;
        assert(run(invalid) == 400 && reads == 2 && calls == before);
    }
    for (unsigned axis=0;axis<256;++axis) {
        const uint8_t input[] = {6,1,0,axis,0,0,0,0};
        assert(run(input) == (axis == 128 ? 400 : 200));
        if (axis != 128) assert(payload == ((uint64_t)axis << 8));
    }
    ok=false; assert(run(move)==503);
    assert(npp_fw_native_pulse_ms()==12);
    assert(!npp_fw_native_release_due(699) && npp_fw_native_release_due(700));
    assert(npp_fw_native_capabilities(false,false,false,false)==16);
    assert(npp_fw_native_capabilities(true,true,true,true)==127);
    assert(npp_fw_native_file_allowed(false,true,true,1)==403);
    assert(npp_fw_native_file_allowed(true,false,true,1)==403);
    assert(npp_fw_native_file_allowed(true,true,false,1)==409);
    assert(npp_fw_native_file_allowed(true,true,true,2097152)==200);
    assert(npp_fw_native_file_allowed(true,true,true,2097153)==400);
    assert(npp_fw_native_ota_admit(false,true,100,1000)==403);
    assert(npp_fw_native_ota_admit(true,true,100,0)==409);
    assert(npp_fw_native_ota_admit(true,true,23,1000)==400);
    assert(npp_fw_native_ota_admit(true,true,1001,1000)==400);
    assert(npp_fw_native_ota_admit(true,true,1000,1000)==200);
}
