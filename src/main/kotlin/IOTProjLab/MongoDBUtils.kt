package com.botofan.IOTProjLab

import com.botofan.IOTProjLab.Extrapolator.lastNAverage
import com.botofan.tryArg
import com.mongodb.ConnectionString
import com.mongodb.MongoClientSettings
import com.mongodb.kotlin.client.coroutine.MongoClient
import com.mongodb.kotlin.client.coroutine.MongoCollection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bson.Document
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

object MongoDBUtils {
   private val db_user = "andreibotofan"
   private val db_pass = "Nicolae2004"
   private val uri = "mongodb+srv://$db_user:$db_pass@cluster0.itgn6wl.mongodb.net/"
   
   val settings = MongoClientSettings.builder()
      .applyConnectionString(ConnectionString(uri))
      .applyToClusterSettings { it.serverSelectionTimeout(5, TimeUnit.SECONDS) }
      .build()
   var mongoClient: MongoClient? = null
      private set
   var readings: MongoCollection<Document>? = null
      private set
   
   fun init(){
      mongoClient = MongoClient.create(settings)
      readings = mongoClient?.getDatabase("temperature_db")?.getCollection("readings")
   }
      
   
   var poolLastXFromBucketForDatabaseUpdate = 5 // how many points of the bucket should it average for the posted value?
   var pLastXCounter = 0 // counter value for bellow
   var pLastXMaxReadings = 5 // after how many reads it should post to the database
   val pLastXMaxReadingsArg = "-writeAfterXReads"
   val poolLastXFromBucketForDatabaseUpdateArg = "-poolForDatabaseUpdate"
   
   data class TemperatureReading(
      val sensorId: String,
      val celsius: Double,
      val timestamp: String = LocalDateTime.now().toString()
   )
   
   fun dbTryArg1(
      args:Array<String>
      ){
      tryArg(args,poolLastXFromBucketForDatabaseUpdateArg) { index,_->
         try {
            poolLastXFromBucketForDatabaseUpdate = maxOf(1,args[index+1].toInt())
         }catch (ex: Exception){
            ex.printStackTrace()
         }
      }
   }
   fun dbTryArg2(
      args:Array<String>
   ){
      tryArg(args,pLastXMaxReadingsArg) { index,_->
         try {
            pLastXMaxReadings = maxOf(1,args[index+1].toInt())
         }catch (ex: Exception){
            ex.printStackTrace()
         }
      }
   }
   
   suspend fun insertReading(
      collection: MongoCollection<Document>?,
      reading: TemperatureReading
   ) {
      collection?.let {collection->
         withContext(Dispatchers.IO) {
            val doc = Document("sensorId", reading.sensorId)
               .append("celsius", reading.celsius)
               .append("timestamp", reading.timestamp)
            
            val result = collection.insertOne(doc)
         }
      }
      
   }
   
   suspend fun insertReadings(
      collection: MongoCollection<Document>,
      vararg readings: TemperatureReading
      ){
      insertReadings(collection,readings.toList())
   }
   
   suspend fun insertReadings(
      collection: MongoCollection<Document>?,
      readings: List<TemperatureReading>
   ){
      collection?.let { collection->
         withContext(Dispatchers.IO) {
            if (readings.isEmpty()) return@withContext
            
            val docs = readings.map {reading->
               Document("sensorId", reading.sensorId)
                  .append("celsius", reading.celsius)
                  .append("timestamp", reading.timestamp)
            }
            
            val result = collection.insertMany(docs)
         }
      }
   }
   
   suspend fun sendDatabaseUpdate(sensors: List<SensorInterface<DataPoint>>){
      val time = LocalDateTime.now().toString()
      
      runCatching {
         MongoDBUtils.insertReadings(
            MongoDBUtils.readings,
            sensors.mapIndexed { index, sensor ->
               MongoDBUtils.TemperatureReading(
                  sensorId = sensor.id,
                  celsius = sensor.bucket.lastNAverage(MongoDBUtils.poolLastXFromBucketForDatabaseUpdate),
                  timestamp = time
               )
            }
         )
      }.onFailure {
         System.err.println("DB insert failed (continuing): ${it.message}")
      }
   }
}