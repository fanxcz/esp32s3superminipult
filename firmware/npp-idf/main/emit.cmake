execute_process(COMMAND "${NPP_COMPILER}" emit-embedded-c "${INPUT}"
    OUTPUT_VARIABLE generated RESULT_VARIABLE status)
if(NOT status EQUAL 0)
    message(FATAL_ERROR "N++ embedded generation failed")
endif()
file(WRITE "${OUTPUT}" "${generated}")
