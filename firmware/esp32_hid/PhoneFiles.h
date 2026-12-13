#pragma once
#include "ff.h"
#include "diskio_impl.h"

static FATFS phoneFs;
static BYTE phoneDrive=FF_DRV_NOT_USED;
static char phonePath[5];
static FIL phoneFile;
static String incomingName, incomingTemp;
static bool fileOpen=false, uploaded=false;
static int fileError=400;
static const ff_diskio_impl_t phoneDiskOps = {
    [](BYTE)->DSTATUS { return 0; },
    [](BYTE)->DSTATUS { return 0; },
    [](BYTE,BYTE* data,uint32_t sector,UINT count)->DRESULT {
        return diskRaw(sector,0,data,count*512,false)==int32_t(count*512)?RES_OK:RES_ERROR;
    },
    [](BYTE,const BYTE* data,uint32_t sector,UINT count)->DRESULT {
        return diskRaw(sector,0,const_cast<BYTE*>(data),count*512,true)==int32_t(count*512)?RES_OK:RES_ERROR;
    },
    [](BYTE,BYTE cmd,void* out)->DRESULT {
        switch(cmd){
            case CTRL_SYNC: return RES_OK;
            case GET_SECTOR_COUNT: *static_cast<LBA_t*>(out)=sectors;return RES_OK;
            case GET_SECTOR_SIZE: *static_cast<WORD*>(out)=512;return RES_OK;
            case GET_BLOCK_SIZE: *static_cast<DWORD*>(out)=1;return RES_OK;
            default:return RES_PARERR;
        }
    }
};

static bool mountPhoneFiles(){
    if (phoneDrive != FF_DRV_NOT_USED) return true;
    if (!claimPhoneDisk()) return false;
    if (ff_diskio_get_drive(&phoneDrive)!=ESP_OK) {
        phoneDrive=FF_DRV_NOT_USED;
        releasePhoneDisk(false);
        return false;
    }
    snprintf(phonePath,sizeof(phonePath),"%u:/",phoneDrive);
    ff_diskio_register(phoneDrive,&phoneDiskOps);
    if (f_mount(&phoneFs,phonePath,1)==FR_OK) return true;
    f_mount(nullptr,phonePath,0);
    ff_diskio_unregister(phoneDrive);
    phoneDrive=FF_DRV_NOT_USED;
    releasePhoneDisk(false);
    return false;
}

static bool sameFileOrigin(){
    return httpServer.header("Origin") == ("http://" + WiFi.softAPIP().toString());
}

static bool phoneFileAccess(){
    if (!pinCode.length()) {
        httpServer.send(403,"text/plain","Set a Wi-Fi PIN first with Set-PIN.bat.");
        return false;
    }
    return permitted();
}

static bool validPhoneFilename(const String& name){
    if (!name.length() || name.length()>96 || name[0]=='.' || name.endsWith(".") || name.endsWith(" ")) return false;
    for (unsigned i=0;i<name.length();i++){
        const unsigned char c=name[i];
        if (c<32 || c==127 || strchr("/\\:\"<>|?*",c)) return false;
    }
    return true;
}

static void cancelPhoneUpload(){
    if(fileOpen){f_close(&phoneFile);fileOpen=false;}
    if(incomingTemp.length())f_unlink(incomingTemp.c_str());
    incomingTemp="";
}

static void phoneUploadChunk(){
    auto& upload=httpServer.upload();
    esp_task_wdt_reset();
    if(upload.status==UPLOAD_FILE_START){
        if(!sameFileOrigin())return;
        if(!pinCode.length() || !httpServer.authenticate("pult",pinCode.c_str()))return;
        if(uploaded){fileError=400;return;}
        fileError=400;
        if(!validPhoneFilename(upload.filename))return;
        if(!mountPhoneFiles()){fileError=409;return;}
        incomingName=String(phonePath)+upload.filename;
        FILINFO existing{};
        FRESULT status=f_stat(incomingName.c_str(),&existing);
        if(status!=FR_NO_FILE){fileError=status==FR_OK?409:500;return;}
        char suffix[20];
        snprintf(suffix,sizeof(suffix),"UP%06lX.TMP",(unsigned long)(esp_random()&0xffffff));
        String candidate=String(phonePath)+suffix;
        if(f_open(&phoneFile,candidate.c_str(),FA_CREATE_NEW|FA_WRITE)!=FR_OK){fileError=507;return;}
        incomingTemp=candidate;
        fileOpen=true;
    }else if(fileOpen && upload.status==UPLOAD_FILE_WRITE){
        UINT written=0;
        if(f_write(&phoneFile,upload.buf,upload.currentSize,&written)!=FR_OK || written!=upload.currentSize){
            fileError=507;
            cancelPhoneUpload();
        }
    }else if(fileOpen && upload.status==UPLOAD_FILE_END){
        const auto result=f_close(&phoneFile);
        fileOpen=false;
        if(result==FR_OK&&f_rename(incomingTemp.c_str(),incomingName.c_str())==FR_OK){
            incomingTemp="";
            uploaded=true;
        }else{
            fileError=500;
            cancelPhoneUpload();
        }
    }else if(fileOpen && upload.status==UPLOAD_FILE_ABORTED){
        cancelPhoneUpload();
    }
}

static void phoneFilesSetup(){
    const char* headers[]={"Origin"};
    httpServer.collectHeaders(headers,1);
    httpServer.on("/files",HTTP_GET,[]{
        if(!phoneFileAccess())return;
        if(!mountPhoneFiles()){
            httpServer.send(409,"text/plain; charset=utf-8","Eject PULT on the PC, keep USB connected, then reload. The disk must use FAT12/FAT16/FAT32.");
            return;
        }
        String page="<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'>"
            "<title>PULT Files</title><style>body{max-width:38em;margin:2em auto;padding:0 1em;font:18px system-ui}button,input{font:inherit;margin:.5em 0}</style>"
            "<h1>Файлы PULT / PULT Files</h1><p>";
        page+=externalDisk?"microSD":"Внутренний диск / Internal drive";
        DWORD freeClusters=0;
        FATFS* fs=nullptr;
        if(f_getfree(phonePath,&freeClusters,&fs)==FR_OK){
            page+=" · Free MiB: "+String(uint64_t(freeClusters)*fs->csize*512/1048576.0,2);
        }
        page+="</p><form action=/files/upload method=post enctype=multipart/form-data><input required type=file name=file><br>"
              "<button>Отправить файл / Upload file</button></form><form action=/files/usb method=post>"
              "<button>Вернуть диск компьютеру / Return drive to PC</button></form><ul>";
        FF_DIR root;
        if(f_opendir(&root,phonePath)==FR_OK){
            FILINFO entry;
            for(int i=0;i<40 && f_readdir(&root,&entry)==FR_OK && entry.fname[0];i++){
                page+="<li>"+htmlEsc(entry.fname)+String(entry.fattrib&AM_DIR?"/":"")+"</li>";
            }
            f_closedir(&root);
        }
        httpServer.send(200,"text/html; charset=utf-8",page+"</ul>");
    });
    httpServer.on("/files/upload",HTTP_POST,[]{
        if(!sameFileOrigin()){httpServer.send(403,"text/plain","Open the uploader from the board address.");return;}
        if(!phoneFileAccess())return;
        cancelPhoneUpload();
        bool ok=uploaded;
        uploaded=false;
        if(ok){
            httpServer.sendHeader("Location","/files");
            httpServer.send(303);
        }else{
            httpServer.send(fileError,"text/plain","Upload failed. Eject PULT first, check filename (no replacement) and available space.");
        }
    },phoneUploadChunk);
    httpServer.on("/files/usb",HTTP_POST,[]{
        if(!sameFileOrigin()){httpServer.send(403,"text/plain","Open the uploader from the board address.");return;}
        if(!phoneFileAccess())return;
        if(phoneDrive!=FF_DRV_NOT_USED){
            cancelPhoneUpload();
            f_mount(nullptr,phonePath,0);
            ff_diskio_unregister(phoneDrive);
            phoneDrive=FF_DRV_NOT_USED;
            releasePhoneDisk(true);
        }
        httpServer.send(200,"text/plain; charset=utf-8","Файлы сохранены. Откройте PULT в Проводнике. Если диск не появился, переподключите USB. / Open PULT on your PC. Reconnect USB if needed.");
    });
}
