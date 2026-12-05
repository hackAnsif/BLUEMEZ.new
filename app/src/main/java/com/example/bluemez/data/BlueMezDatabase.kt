package com.example.bluemez.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class BlueMezTypeConverters {
    @TypeConverter fun fromTrustStatus(v: TrustStatus): String = v.name
    @TypeConverter fun toTrustStatus(v: String): TrustStatus = TrustStatus.valueOf(v)

    @TypeConverter fun fromConnectivity(v: PeerConnectivityStatus): String = v.name
    @TypeConverter fun toConnectivity(v: String): PeerConnectivityStatus = PeerConnectivityStatus.valueOf(v)

    @TypeConverter fun fromMsgStatus(v: MessageStatus): String = v.name
    @TypeConverter fun toMsgStatus(v: String): MessageStatus = MessageStatus.valueOf(v)

    @TypeConverter fun fromRelayStatus(v: RelayItemStatus): String = v.name
    @TypeConverter fun toRelayStatus(v: String): RelayItemStatus = RelayItemStatus.valueOf(v)

    @TypeConverter fun fromTransferDir(v: TransferDirection): String = v.name
    @TypeConverter fun toTransferDir(v: String): TransferDirection = TransferDirection.valueOf(v)

    @TypeConverter fun fromTransferStatus(v: TransferStatus): String = v.name
    @TypeConverter fun toTransferStatus(v: String): TransferStatus = TransferStatus.valueOf(v)
}

@Database(
    entities = [
        PeerEntity::class,
        MessageEntity::class,
        RelayQueueEntity::class,
        DeduplicationEntity::class,
        FileTransferEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(BlueMezTypeConverters::class)
abstract class BlueMezDatabase : RoomDatabase() {
    abstract fun peerDao(): PeerDao
    abstract fun messageDao(): MessageDao
    abstract fun relayQueueDao(): RelayQueueDao
    abstract fun deduplicationDao(): DeduplicationDao
    abstract fun fileTransferDao(): FileTransferDao

    companion object {
        @Volatile
        private var INSTANCE: BlueMezDatabase? = null

        fun getInstance(context: Context): BlueMezDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    BlueMezDatabase::class.java,
                    "bluemez_offline.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
