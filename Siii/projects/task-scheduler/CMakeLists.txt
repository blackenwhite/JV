cmake_minimum_required(VERSION 3.20)
project(task_scheduler LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(scheduler task.cpp scheduler.cpp)
target_include_directories(scheduler PUBLIC ${CMAKE_CURRENT_SOURCE_DIR})

add_executable(scheduler_demo main.cpp)
target_link_libraries(scheduler_demo PRIVATE scheduler)

enable_testing()
add_executable(test_task test_task.cpp)
target_link_libraries(test_task PRIVATE scheduler)
add_test(NAME task_format COMMAND test_task)

add_executable(test_scheduler test_scheduler.cpp)
target_link_libraries(test_scheduler PRIVATE scheduler)
add_test(NAME scheduler_fixed_time COMMAND test_scheduler)