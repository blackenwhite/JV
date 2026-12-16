cmake_minimum_required(VERSION 3.20)
project(task_scheduler LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(scheduler
  task.cpp scheduler.cpp cron.cpp clock_bridge.cpp
  executor.cpp job_source.cpp job_puller.cpp retry_policy.cpp
  intake.cpp economics.cpp sla.cpp)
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

add_executable(test_cron test_cron.cpp)
target_link_libraries(test_cron PRIVATE scheduler)
add_test(NAME cron_schedule COMMAND test_cron)

add_executable(test_executor test_executor.cpp)
target_link_libraries(test_executor PRIVATE scheduler)
add_test(NAME executor_behavior COMMAND test_executor)

add_executable(test_job_source test_job_source.cpp)
target_link_libraries(test_job_source PRIVATE scheduler)
add_test(NAME job_puller COMMAND test_job_source)

add_executable(test_fault_tolerance test_fault_tolerance.cpp)
target_link_libraries(test_fault_tolerance PRIVATE scheduler)
add_test(NAME fault_tolerance COMMAND test_fault_tolerance)

add_executable(test_intake test_intake.cpp)
target_link_libraries(test_intake PRIVATE scheduler)
add_test(NAME intake_submit COMMAND test_intake)

add_executable(test_economics test_economics.cpp)
target_link_libraries(test_economics PRIVATE scheduler)
add_test(NAME unit_economics COMMAND test_economics)

add_executable(test_sla test_sla.cpp)
target_link_libraries(test_sla PRIVATE scheduler)
add_test(NAME sla_alert COMMAND test_sla)

option(SCHED_WITH_POSTGRES "Build the Postgres-backed job source" OFF)
if(SCHED_WITH_POSTGRES)
  find_package(PostgreSQL REQUIRED)
  target_sources(scheduler PRIVATE postgres_job_source.cpp)
  target_link_libraries(scheduler PUBLIC PostgreSQL::PostgreSQL)
  target_compile_definitions(scheduler PUBLIC SCHED_HAS_POSTGRES=1)

  add_executable(test_postgres_source test_postgres_source.cpp)
  target_link_libraries(test_postgres_source PRIVATE scheduler)
  add_test(NAME postgres_job_source COMMAND test_postgres_source)

  add_executable(test_rebalance test_rebalance.cpp)
  target_link_libraries(test_rebalance PRIVATE scheduler)
  add_test(NAME postgres_rebalance COMMAND test_rebalance)
  set_tests_properties(postgres_rebalance PROPERTIES SKIP_RETURN_CODE 77)

  add_executable(sla_demo sla_demo.cpp)
  target_link_libraries(sla_demo PRIVATE scheduler)
endif()