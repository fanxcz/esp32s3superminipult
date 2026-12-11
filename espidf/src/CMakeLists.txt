FILE(GLOB_RECURSE app_sources ${CMAKE_SOURCE_DIR}/src/*.c)

idf_component_register(SRCS ${app_sources}
                       INCLUDE_DIRS .
                       PRIV_REQUIRES esp_tinyusb tinyusb esp_wifi esp_netif esp_http_server nvs_flash lwip)
