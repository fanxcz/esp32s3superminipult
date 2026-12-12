package com.esp.pult;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.IntConsumer;

final class Firmware {
    static final int LIMIT=0x1e0000;
    final byte[] bytes;
    final String hash,image;
    private static String hex(byte[] data){
        StringBuilder s=new StringBuilder();
        for(byte b:data)s.append(String.format(Locale.ROOT,"%02x",b&255));
        return s.toString();
    }
    private static void require(boolean good,String msg)throws IOException{
        if(!good)throw new IOException(msg);
    }
    private int le(int pos){
        return (bytes[pos]&255)|((bytes[pos+1]&255)<<8)|((bytes[pos+2]&255)<<16)|(bytes[pos+3]<<24);
    }
    Firmware(InputStream stream)throws Exception{
        try(InputStream in=stream; ByteArrayOutputStream data=new ByteArrayOutputStream()){
            byte[] buf=new byte[16384];
            int n;
            while((n=in.read(buf))!=-1){
                require(data.size()+n<=LIMIT,Lang.t("Файл больше раздела OTA (1920 КиБ)","File exceeds partition size"));
                data.write(buf,0,n);
            }
            bytes=data.toByteArray();
        }
        require(bytes.length>=288 && (bytes[0]&255)==233 && bytes[12]==9 && bytes[13]==0,
                Lang.t("Нужен образ приложения ESP32-S3 в формате BIN","Select an application image"));
        require(le(32)==0xabcd5432 && bytes[23]==1,Lang.t("Выберите приложение с SHA-256, без загрузчика и разделов","Select an ESP32-S3 application"));
        int count=bytes[1]&255,pos=24,crc=0xef;
        require(count>0 && count<=16,Lang.t("Неверное число сегментов","Invalid segment count"));
        for(int i=0;i<count;i++){
            require(pos+8<=bytes.length,Lang.t("Повреждён заголовок сегмента","Invalid header"));
            int size=le(pos+4);pos+=8;
            require(size>=0 && size<=bytes.length-pos,Lang.t("Повреждён сегмент","Invalid segment"));
            for(int j=0;j<size;j++)crc^=bytes[pos++]&255;
        }
        int end=(pos+16)&~15;
        require(end+32==bytes.length && (bytes[end-1]&255)==crc,Lang.t("Проверьте длину и контрольную сумму BIN","Check size and checksum"));
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        sha.update(bytes,0,end);
        byte[] digest=sha.digest();
        require(MessageDigest.isEqual(digest,Arrays.copyOfRange(bytes,end,end+32)),Lang.t("SHA-256 образа не совпала","Image SHA-256 mismatch"));
        image=hex(digest);hash=hex(sha.digest(bytes));
    }
    interface Route { HttpURLConnection connect() throws IOException; }
    private static HttpURLConnection open(Route route,String pin)throws Exception{
        HttpURLConnection c=route.connect();
        c.setConnectTimeout(5000);c.setReadTimeout(60000);
        c.setUseCaches(false);c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Authorization","Basic "+Base64.getEncoder().encodeToString(("pult:"+pin).getBytes(StandardCharsets.US_ASCII)));
        c.setRequestProperty("Connection","close");
        return c;
    }
    void upload(Route route,String pin,IntConsumer progress)throws Exception{
        require(pin.matches("[0-9]{8}"),Lang.t("Введите 8 цифр PIN","Enter an 8-digit PIN"));
        HttpURLConnection probe=open(route,pin);
        try{
            int code=probe.getResponseCode();
            require(code==200,code==403?Lang.t("Сначала задайте PIN через Set-PIN.bat","Set a PIN first"):code==401?Lang.t("Проверьте PIN","Check PIN"):Lang.t("OTA недоступно · HTTP ","OTA unavailable · HTTP ")+code);
        }finally{probe.disconnect();}
        String boundary="Pult"+UUID.randomUUID().toString().replace("-","");
        byte[] prefix=("--"+boundary+"\r\nContent-Disposition: form-data; name=\"image\"; filename=\"esp32_hid.ino.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        byte[] suffix=("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.US_ASCII);
        HttpURLConnection c=open(route,pin);
        try{
            c.setDoOutput(true);c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);
            c.setFixedLengthStreamingMode(prefix.length+bytes.length+suffix.length);
            try(OutputStream out=c.getOutputStream()){
                out.write(prefix);
                for(int off=0;off<bytes.length;){
                    int n=Math.min(16384,bytes.length-off);
                    out.write(bytes,off,n);off+=n;progress.accept(off*100/bytes.length);
                }
                out.write(suffix);
            }
            int code=c.getResponseCode();
            require(code==200,Lang.t("Плата отклонила файл · HTTP ","Board rejected update ")+code+Lang.t(". Проверьте BOOT и PIN",". Check BOOT and PIN"));
            try(BufferedReader in=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8))){
                String result=in.readLine();
                require(result!=null && result.startsWith("Updated."),Lang.t("Нет подтверждения записи","No confirmation"));
            }
        }finally{c.disconnect();}
    }
}
