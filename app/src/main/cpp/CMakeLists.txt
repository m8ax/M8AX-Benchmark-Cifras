# mi motor en C++, a pelo, sin librerias gordas
cmake_minimum_required(VERSION 3.22)
project(m8axcifras)
add_library(m8axcifras SHARED cifras.cpp)
target_compile_options(m8axcifras PRIVATE -O3 -flto -fno-exceptions -fno-rtti -fvisibility=hidden)
target_link_options(m8axcifras PRIVATE -flto)
