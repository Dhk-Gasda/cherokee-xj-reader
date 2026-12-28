idf_component_register(SRCS "principal.cpp" "linha_esp.cpp" "ccd_esp.cpp" "placa.cpp" "usb.cpp" "ble.cpp" "guarda_esp.cpp" "programas_esp.cpp"
                       PRIV_REQUIRES nucleo bt nvs_flash esp_driver_uart esp_driver_gpio esp_driver_usb_serial_jtag
                                     esp_adc esp_timer esp_app_format esp_partition app_update esp_hw_support)
