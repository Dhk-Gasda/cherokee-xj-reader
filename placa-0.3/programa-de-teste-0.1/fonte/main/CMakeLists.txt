idf_component_register(SRCS "principal.cpp" "placa_esp.cpp" "pulso.cpp"
                       PRIV_REQUIRES nucleo esp_driver_uart esp_driver_gpio esp_driver_gptimer esp_driver_usb_serial_jtag
                                     esp_adc esp_timer esp_hw_support)
