package com.botofan.IOTProjLab

interface SensorInterface<T> {
   val id: String
   fun onRead():T
   
   val bucket:ArrayDeque<T>
}