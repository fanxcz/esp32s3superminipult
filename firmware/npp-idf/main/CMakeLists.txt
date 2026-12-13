if(NOT DEFINED ENV{NPP_COMPILER})
    message(FATAL_ERROR "Set NPP_COMPILER to the absolute path of the host N++ compiler.")
endif()
if(NOT IDF_TARGET STREQUAL "esp32s3")
    message(FATAL_ERROR "The first native Pult IDF target is ESP32-S3.")
endif()
set(source "${CMAKE_CURRENT_LIST_DIR}/controller.npp")
set(generated "${CMAKE_CURRENT_BINARY_DIR}/controller.c")
idf_component_register(SRCS hal.c "${generated}"
    EMBED_TXTFILES page.html
    PRIV_REQUIRES esp_driver_usb_serial_jtag esp_wifi esp_event esp_netif esp_http_server
                  nvs_flash esp_timer esp_hw_support bootloader_support mbedtls)
add_custom_command(OUTPUT "${generated}"
    COMMAND "${CMAKE_COMMAND}" "-DNPP_COMPILER=$ENV{NPP_COMPILER}" "-DINPUT=${source}"
        "-DOUTPUT=${generated}" -P "${CMAKE_CURRENT_LIST_DIR}/emit.cmake"
    DEPENDS "${source}" "$ENV{NPP_COMPILER}" "${CMAKE_CURRENT_LIST_DIR}/emit.cmake"
    VERBATIM)
