package com.botofan.IOTProjExam

import com.botofan.IOTProjLab.Dallas18B20
import com.botofan.IOTProjLab.DataPoint
import com.botofan.IOTProjLab.Injector
import com.botofan.IOTProjLab.ProjLabMain.toMillis
import com.botofan.IOTProjLab.SensorInterface
import com.botofan.tryArg
import com.pi4j.context.Context
import com.pi4j.io.gpio.digital.DigitalInput
import com.pi4j.io.gpio.digital.DigitalInputConfigBuilder
import com.pi4j.io.gpio.digital.DigitalInputProvider
import com.pi4j.io.gpio.digital.DigitalOutput
import com.pi4j.io.gpio.digital.DigitalOutputConfigBuilder
import com.pi4j.io.gpio.digital.DigitalOutputProvider
import com.pi4j.io.gpio.digital.DigitalState.LOW
import com.pi4j.io.gpio.digital.PullResistance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime

object ProjExamMain {
   
   /**
    * ## Requirements:
    * - window senses when its open or closed
    * - when window is open, it watches temperature, if it goes above by X or bellow by Y of a specified value,
    * it will then send an allert (beep for example, and a server notification maybe) after T
    * time delay passes since temperature dropped outside the boundaries
    * - actionate one of the pins to close a valve, the pin doesn't neccesarily have to be wired to anything
    * but it would be appreciated. A LED for example.
    *
    * - when window gets closed, the delay will be reset
    *
    * ## Hardware interface:
    * - 1 pinIn for Dallas
    * - 1 pinIn for window
    * - 1 pinOut for output to valve
    * */
   val tempSensorsPin = 4 // just a reminder
   val magneticPin = 23
   val outputToValvePin = 24
   
   val scope = CoroutineScope(Dispatchers.Default)
   var countingJob: Job? = null
   var countFinishSeconds = 60 * 5 // 5 minutes
   
   lateinit var pi: Context
   lateinit var tempSensor: SensorInterface<DataPoint>
   var windowState : Boolean = false // false means OPEN
   var minTemp = 22.0
   var maxTemp = 24.0
   val bucketSize = 10
   lateinit var outputToValve: DigitalOutput
   
   fun printHelp(){
      println("""
         -h,-help : Help
         -delay : <Int> In seconds, how many seconds after the window was open AND temperature dropped outside the range given that it should close the valve. Default ${countFinishSeconds}
         -rangeMax : <Double> Upper bound of the temperature margin. Default ${maxTemp}
         -rangeMin : <Double> Lower bound of the temperature margin. Default ${minTemp}
      """.trimIndent())
   }
   
   fun ProjectExamMain(args:Array<String>){
      
      if(tryArg(args,"-h","-help") { index,_->
         printHelp()
      }){
         return
      }
      tryArg(args,"-rangeMax") { index,_->
         maxTemp = args[index+1].toDouble()
      }
      tryArg(args,"-rangeMin") { index,_->
         minTemp = args[index+1].toDouble()
      }
      tryArg(args,"-delay") { index,_->
         countFinishSeconds = args[index+1].toInt()
      }
      
      
      init()
      
      Thread.sleep(Long.MAX_VALUE)
   }
   
   fun init(){
      pi = Injector.getPi4Context()
      val dallases = Dallas18B20.sensors()
      println("Found ${dallases.size} sensors")
      
      require(dallases.isNotEmpty()){
         "No temperature sensor attached"
      }
      
      // Setup temperature readings
      tempSensor = object: SensorInterface<DataPoint>{
         override val id: String
            get() = dallases[0].id
         
         override fun onRead(): DataPoint {
            val r = Dallas18B20.readTemp(dallases[0].id)
            val data = DataPoint(LocalDateTime.now().toMillis(),r)
            
            while(bucket.size >= bucketSize){
               bucket.removeFirst()
            }
            bucket.add(data)
            
            return data
         }
         
         override val bucket: ArrayDeque<DataPoint> = ArrayDeque(bucketSize)
      }
      
      // Setup magnetic sensor
      MagneticSensor.startReading(pi,magneticPin,{
         onWIndowChange(it)
      },{
         onWIndowChange(it)
      })
      
      // Setup valve closing request mechanism
      val outputValveConfig = DigitalOutputConfigBuilder.newInstance(pi)
         .bcm(outputToValvePin)
         .initial(LOW)
         .shutdown(LOW)
         .build()
      outputToValve = pi.digitalOutput<DigitalOutputProvider>().create(outputValveConfig)
      
   }
   
   suspend fun requestCloseValve(){
      outputToValve.high()
      delay(2000)
      outputToValve.low()
   }
   
   var beepJob:Job? = null
   suspend fun beepFor2Minutes(){
      beepJob = scope.launch {
         // TODO Finish the beeping part
      }
   }
   fun stopBeeping(){
      beepJob?.cancel()
      beepJob = null
      // TODO Finish the cancelation of the beep (for example setting the state to LOW for the difuzor)
   }
   
   fun onWIndowChange(value:Boolean){
      windowState = value
      println("Window is now ${if(windowState)"Closed" else "Open"}")
      
      if(windowState){
         stopCounting()
         stopBeeping()
         outputToValve.low() // in case the count gets canceled while the valve dialog is going on
      }else{
         startCounting(
            onFinish = {
               requestCloseValve()
               beepFor2Minutes()
            }
         )
      }
   }
   
   fun startCounting(onFinish:suspend ()-> Unit){
      countingJob = scope.launch {
         
         var tempIsNormal = true
         while(tempIsNormal){
            
            delay(5000)
            
            val reading = tempSensor.onRead()
            
            if(reading.value !in minTemp..maxTemp){
               tempIsNormal = false
            }
         }
         
         println("Temperature went outside the norm, starting count")
         
         for(i in 0 until countFinishSeconds){
            delay(1000)
         }
         onFinish.invoke()
      }
   }
   fun stopCounting(){
      countingJob?.cancel()
      countingJob = null
   }
   
}