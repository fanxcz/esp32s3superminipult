#pragma once
#include "USBMSC.h"
#include "PocketDisk.h"
#include "esp_partition.h"
struct FlashArea {
    const esp_partition_t *part;
    bool read(unsigned at,void *b,unsigned n){return esp_partition_read(part,at,b,n)==ESP_OK;}
    bool erase(unsigned at){return esp_partition_erase_range(part,at,4096)==ESP_OK;}
    bool write(unsigned at,const void *b,unsigned n){return esp_partition_write(part,at,b,n)==ESP_OK;}
};
static PocketDisk<FlashArea> pocket;
static USBMSC drive;
static bool externalDisk=false;
static uint32_t sectors=0;
static volatile bool ejected=false;
static volatile uint32_t ioErrors=0;
static SemaphoreHandle_t diskMutex;
static bool phoneOwnsDisk=false;
static int32_t diskRaw(uint32_t lba,uint32_t offset,uint8_t* data,uint32_t size,bool writing){
    if(!sectors)return -1;
    if(!externalDisk)return pocket.io(lba,offset,data,size,writing);
    uint64_t pos=uint64_t(lba)*512+offset;
    if(pos+size>uint64_t(sectors)*512)return -1;
    static uint8_t block[512];
    uint32_t left=size;
    while(left){
        uint32_t i=pos/512,k=pos%512,n=512-k;
        if(n>left)n=left;
        if((!writing||n<512)&&!SD.readRAW(block,i))return -1;
        if(writing){memcpy(block+k,data,n);if(!SD.writeRAW(block,i))return -1;}
        else memcpy(data,block+k,n);
        pos+=n;data+=n;left-=n;
    }
    return size;
}
static int32_t diskIO(uint32_t lba,uint32_t offset,uint8_t* data,uint32_t size,bool writing){
    if (!diskMutex || xSemaphoreTake(diskMutex, pdMS_TO_TICKS(500)) != pdTRUE) return -1;
    int32_t result = ejected || phoneOwnsDisk ? -1 : diskRaw(lba,offset,data,size,writing);
    xSemaphoreGive(diskMutex);
    return result;
}
static bool claimPhoneDisk(){
    if (!diskMutex || xSemaphoreTake(diskMutex, pdMS_TO_TICKS(500)) != pdTRUE) return false;
    bool available = sectors && ejected && !phoneOwnsDisk;
    if (available) phoneOwnsDisk = true;
    xSemaphoreGive(diskMutex);
    return available;
}
static void releasePhoneDisk(bool publish){
    xSemaphoreTake(diskMutex,portMAX_DELAY);
    phoneOwnsDisk = false;
    if (publish) {
        ejected = false;
        drive.mediaPresent(true);
    }
    xSemaphoreGive(diskMutex);
}
static void driveStart(){
    diskMutex = xSemaphoreCreateMutex();
    if(externalDisk){
        if(sdReady&&SD.sectorSize()==512)sectors=SD.numSectors();
        sdReady=false; // No filesystem calls while host owns the SD card.
    }else{
        auto p=esp_partition_find_first(ESP_PARTITION_TYPE_DATA,ESP_PARTITION_SUBTYPE_DATA_SPIFFS,"spiffs");
        if(p && p->address+p->size==0x3f0000 && p->size%4096==0 &&
           pocket.mount({p},p->size/4096))sectors=(p->size/4096-4)*7;
    }
    drive.vendorID("PULT");
    drive.productID(externalDisk?"Pult microSD":"Pult Pocket");
    drive.productRevision("0330");
    drive.onRead([](uint32_t l,uint32_t o,void *d,uint32_t n)->int32_t{
        int32_t r=diskIO(l,o,(uint8_t*)d,n,false);if(r<0)ioErrors++;return r;
    });
    drive.onWrite([](uint32_t l,uint32_t o,uint8_t*d,uint32_t n)->int32_t{
        int32_t r=diskIO(l,o,d,n,true);if(r<0)ioErrors++;return r;
    });
    drive.onStartStop([](uint8_t,bool start,bool eject)->bool{
        if (!diskMutex || xSemaphoreTake(diskMutex,pdMS_TO_TICKS(500)) != pdTRUE) return false;
        bool permitted = !start || !phoneOwnsDisk;
        if (eject && permitted) {
            ejected = !start;
            drive.mediaPresent(start && sectors > 0);
        }
        xSemaphoreGive(diskMutex);
        return permitted;
    });
    drive.isWritable(true);
    bool ok=drive.begin(sectors?sectors:196,512);
    drive.mediaPresent(ok&&sectors>0);
}
