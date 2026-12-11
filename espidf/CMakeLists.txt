# ESP-IDF проект: PULT ESP32 — низкоуровневый порт Arduino-прошивки
# Требует ESP-IDF v5.x: https://docs.espressif.com/projects/esp-idf/ru/latest/esp32s3/get-started/
# Сборка:  . $IDF_PATH/export.sh  (Windows: export.bat)  затем  idf.py build flash monitor
cmake_minimum_required(VERSION 3.16)
include($ENV{IDF_PATH}/tools/cmake/project.cmake)
project(pult_esp32)
