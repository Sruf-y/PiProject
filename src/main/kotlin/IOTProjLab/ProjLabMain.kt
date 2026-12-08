package com.botofan.IOTProjLab

import com.botofan.IOTProjLab.Extrapolator.lastNAverage
import com.botofan.tryArg
import com.mongodb.kotlin.client.coroutine.MongoClient
import com.pi4j.context.Context
import com.pi4j.io.gpio.digital.DigitalOutput
import com.pi4j.io.gpio.digital.DigitalOutputConfigBuilder
import com.pi4j.io.gpio.digital.DigitalOutputProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import com.pi4j.io.gpio.digital.DigitalState.LOW
import com.pi4j.util.Console
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.serialization.InternalSerializationApi
import org.bson.Document
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.text.format

object ProjLabMain {
   
   lateinit var pi: Context
   lateinit var console: Console
   
   lateinit var led: DigitalOutput
   val sensors: ArrayList<SensorInterface<DataPoint>> = ArrayList()
   
   var dataFormat: String = "%.2f"
   var delayMillis: Long = 1000
   
   var bucketSize: Int = 10
   var extrapolatorWindowSize = 10
   var extrapolatorPoints = 10
   fun <T>ArrayDeque<T>.isFull(): Boolean {
      return this.size >= bucketSize
   }
   
   fun LocalDateTime.toMillis():Long{
      return this.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
   }
   
   fun Long.toLocalDateTime(): LocalDateTime{
      return Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDateTime()
   }
   
   val scope = CoroutineScope(Dispatchers.Default)
   
   val printLines: ArrayList<String> = ArrayList()
   
   fun printBlock(lines: List<String>, prevLineCount: Int): Int {
      if(printNormal){
         lines.forEach { println(it) }
      }else{
         if (prevLineCount > 0) {
            print("\u001B[${prevLineCount}A")  // cursor up N lines
         }
         print("\u001B[J")                       // clear from cursor to end of screen
         lines.forEach { println(it) }
         System.out.flush()
      }
      
      return lines.size
   }
   var printNormal = false
   fun printlb(message:String){
      printLines.add(message)
   }
   
   fun displayArgs() {
      println(
         """
      =====================================================
      Arguments:
      -h,-help : show help
      -bs,-bucketSize : set the bucketing size. Default is ${bucketSize}. Minimum is 3
      -ep,-extrapolatedPoints : set the extrapolated number of points. Default is ${extrapolatorPoints}. Minimum is 3
      -format : set the format for the readings. Ex: %1.f or %.f or %2.2f. Default is ${dataFormat}
      -delay : set the loop delay. Default is ${delayMillis}
      -pr,-printReadings : print temperature readings. false/true. Default ${printTemperatureReadings}
      -pb,-printBuckets : print bucket values. false/true. Default ${printBucketValues}
      -pn, printNormal : uses the normal way of printing instead of resetting the cursor. Default is ${printNormal}
      -nValuesForBadSenzor : how many of the latest values to take into account when determining the bad sensor. Default ${nConsideredForAveragingBadSenzor}
      -windowSize : Size of the window used by the extrapolator out of the available bucket. Default ${extrapolatorWindowSize}
      -badSenzorPoolingSize : How many reads before the bad senzor is decided. Default is ${badSenzorPoolingSize}
      ${MongoDBUtils.poolLastXFromBucketForDatabaseUpdateArg} : How many points to average from buckets to post to the database. Default is ${MongoDBUtils.poolLastXFromBucketForDatabaseUpdate}
      ${MongoDBUtils.pLastXMaxReadingsArg} : How many readings it should wait before posting the bucket average to the database. Default is ${MongoDBUtils.pLastXMaxReadings}
      =====================================================
   """.trimIndent()
      )
   }
   
   fun List<DataPoint>.format(format:String): String{
      return "["+this.joinToString(", ") { String.format(format,it.value) }+"]"
   }
   
   fun List<DataPoint>.average():Double{
      return this.map { it.value }.average()
   }
   
   var printTemperatureReadings = false
   var printBucketValues = true
   var badSenzorPoolingSize = 3
   var nConsideredForAveragingBadSenzor = 5
   
   fun ProjectLabMain(args:Array<String>){
      
      if (args.isNotEmpty()) {
         
         if(tryArg(args,"-h","-help", requiredIndex = 0) { index, _->
               displayArgs()
            }){
            return
         }
         tryArg(args,"-bucketSize","-bs"){ index, _->
            try {
               bucketSize = maxOf(args[index + 1].toInt(),3)
            } catch (ex: Exception) {
               throw Exception("Expected integer after \"-bucketSize\"",ex)
            }
         }
         tryArg(args,"-format"){ index, _->
            try {
               val newformat = args[index + 1]
               String.format(newformat, 1.0) // try to see if the format is good or not
               dataFormat = newformat
               
            } catch (ex: Exception) {
               throw Exception("Invalid format provided after \"-format\"",ex)
            }
         }
         tryArg(args,"-delayTime"){ index, _->
            try {
               delayMillis = args[index + 1].toLong()
            } catch (ex: Exception) {
               throw Exception("Expected long after \"-delayTime\"",ex)
            }
         }
         tryArg(args,"-pr","-printReadings") { index, _->
            try {
               printTemperatureReadings = args[index + 1].toBoolean()
            } catch (ex: Exception) {
               throw Exception("Expected boolean after \"-printReadings\"",ex)
            }
         }
         tryArg(args,"-pb","-printBuckets") { index, _->
            try {
               printBucketValues = args[index + 1].toBoolean()
            } catch (ex: Exception) {
               throw Exception("Expected boolean after \"-printBuckets\"",ex)
            }
         }
         tryArg(args,"-pn","-printNormal") { index, _->
            printNormal = true
         }
         tryArg(args,"-nValuesForBadSenzor"){ index, _->
            nConsideredForAveragingBadSenzor = maxOf(args[index + 1].toInt(),1)
            println("Hehe hihi")
         }
         tryArg(args,"-windowSize") { index, _->
            extrapolatorWindowSize = maxOf(args[index + 1].toInt(),3)
         }
         tryArg(args,"-ep","-extrapolatedPoints"){ index, _->
            extrapolatorPoints = maxOf(args[index + 1].toInt(),3)
         }
         tryArg(args,"-badSenzorPoolingSize") {index,_->
            badSenzorPoolingSize = maxOf(args[index + 1].toInt(),1)
         }
         MongoDBUtils.dbTryArg1(args)
         MongoDBUtils.dbTryArg2(args)
      }
      
      scope.launch {
         ServerUtils.serverMain()
      }
      
      // on-close hook / on-terminate hook
      Runtime.getRuntime().addShutdownHook(
         Thread {
            MongoDBUtils.mongoClient?.close()
         }
      )
      
      try {
         println("=============== Program Start ===============")
         init()
         
         var prevLineCount = 0
         
         runBlocking {
            while (true) {
               
               printlb("=========================================================")
               receiveInputs()
               
               proccessInputs()
               
               prevLineCount = printBlock(printLines,prevLineCount)
               printLines.clear()
               
               Thread.sleep(delayMillis)
               
            }
         }
         
      } catch (e: Throwable) {
         e.printStackTrace()
      } finally {
         MongoDBUtils.mongoClient?.close()
         pi.shutdown()
      }
   }
   
   /**
    * Setup pins and initialize objects. And buckets
    * */
   fun init() {
      pi = Injector.getPi4Context()
      console = Injector.getPi4Console()
      println("Found ${pi.providers().all.size} providers:")
      pi.providers().all.forEach { println("${it.value.id}  ${it.value.type}  ${it.value.javaClass.simpleName}") }
      println("++++++++++++++++++++++++++++++++++++++++++++++")
      MongoDBUtils.init()
      println("Initialized database connection")
      // ################## Bucket setup
      
      val dallases = Dallas18B20.sensors()
      println("Found ${dallases.size} sensors")
      
      dallases.forEachIndexed { index,sensor->
         sensors.add(
            object : SensorInterface<DataPoint> {
               override val id: String = dallases[index].id
               
               
               override fun onRead(): DataPoint {
                  val r = Dallas18B20.readTemp(dallases[index].id)
                  if (printTemperatureReadings) {
                     printlb("Read from sensor ${dallases[index].id} value $r")
                  }
                  return DataPoint(LocalDateTime.now().toMillis(), r)
               }
               
               override val bucket: ArrayDeque<DataPoint> = ArrayDeque(bucketSize)
               
            }
         )
      }
      
      
      // ################## Pins and info #####################
      val LED_PIN = 27
      
      // ########################## Set outputs ###########################
      val ledConfig = DigitalOutputConfigBuilder.newInstance(pi)
         .bcm(LED_PIN)
         .initial(LOW)
         .shutdown(LOW)
         .build()
      led = pi.digitalOutput<DigitalOutputProvider>().create(ledConfig)
      
      // ########################### Set Inputs ##################################
   }
   
   /**
    * Receive inputs.
    * ## Requirements
    * * Read new inputs
    * * Store new inputs in a bucket
    * * Coagulate full bucket
    * */
   fun receiveInputs() {
      
      sensors.forEachIndexed { index,sensor->
         try {
            val temp = sensor.onRead()
            if (sensor.bucket.isFull()) {
               sensor.bucket.removeFirstOrNull()
               sensor.bucket.add(temp)
            }else{
               sensor.bucket.add(temp)
            }
            
         }catch (ex: Exception){
            ex.printStackTrace()
         }
      }
      
      if(printBucketValues) {
         sensors.forEachIndexed { index, sensor ->
            printlb("Bucket-$index: " + sensor.bucket.format(dataFormat))
         }
      }
   }
   
   /**
    * Proccess new received inputs.
    *
    * ## Requirements
    * * Proccess current bucket of inputs and its history
    * */
   var proccessInputsPoolCur = 0
   var badSensorIndex:Int? = null
   suspend fun proccessInputs() {
      
      if(proccessInputsPoolCur>=badSenzorPoolingSize){
         
         badSensorIndex = Extrapolator.getBadSensorIndex(sensors, sensorLeeway = 1.5, recentN = nConsideredForAveragingBadSenzor)
         
         proccessInputsPoolCur = 0
      }else{
         proccessInputsPoolCur +=1
      }
      
      if(MongoDBUtils.pLastXCounter >= MongoDBUtils.pLastXMaxReadings){
         
         MongoDBUtils.sendDatabaseUpdate(sensors)
         
         MongoDBUtils.pLastXCounter = 0
      }else{
         MongoDBUtils.pLastXCounter += 1
      }
      sendSiteUpdate(badSensorIndex)
   }
   
   /**
    * ## Requirements:
    * * Send an api update through a socket.
    * */
   @OptIn(InternalSerializationApi::class)
   fun sendSiteUpdate(badSensorIndex: Int?) {
      ServerUtils.sendAllUpdates(sensors,badSensorIndex){ bucket->
         Extrapolator.processDegradationCurve(bucket, max_window_size = extrapolatorWindowSize, maxPoints = extrapolatorPoints)
      }
   }
   
   
}
