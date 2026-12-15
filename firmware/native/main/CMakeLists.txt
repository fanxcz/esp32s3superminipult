if(NOT DEFINED ENV{NPP_COMPILER})
    message(FATAL_ERROR "Set NPP_COMPILER")
endif()
set(source "${CMAKE_CURRENT_LIST_DIR}/controller.npp")
set(generated "${CMAKE_CURRENT_BINARY_DIR}/controller.c")
file(GLOB sdk_modules "${NPP_IDF_SDK}/stdlib/*.npp")
idf_component_register(SRCS hal.c "${generated}" EMBED_TXTFILES page.html
    PRIV_REQUIRES npp_sdk npp_sdk_usb esp_http_server esp_timer esp_hw_support bootloader_support mbedtls heap freertos)
add_custom_command(OUTPUT "${generated}"
    COMMAND "${CMAKE_COMMAND}" "-DNPP_COMPILER=$ENV{NPP_COMPILER}" "-DINPUT=${source}" "-DOUTPUT=${generated}" "-DNPP_STD_DIR=${NPP_IDF_SDK}/stdlib" -P "${CMAKE_CURRENT_LIST_DIR}/emit.cmake"
    DEPENDS "${source}" ${sdk_modules} "$ENV{NPP_COMPILER}" "${CMAKE_CURRENT_LIST_DIR}/emit.cmake" VERBATIM)
