package oap.mail.mongo;

import com.mongodb.ErrorCategory;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoCursor;
import com.mongodb.client.model.Filters;
import lombok.extern.slf4j.Slf4j;
import oap.mail.MailQueuePersistence;
import oap.mail.Message;
import oap.reflect.TypeRef;
import oap.storage.mongo.JsonCodec;
import oap.storage.mongo.MongoClient;
import org.bson.codecs.configuration.CodecRegistries;
import org.bson.codecs.configuration.CodecRegistry;

import java.util.Iterator;

@Slf4j
public class MailQueuePersistenceMongo implements MailQueuePersistence {
    private final MongoCollection<MessageData> collection;

    public MailQueuePersistenceMongo( MongoClient mongoClient, String collectionName ) {
        CodecRegistry codecRegistry = CodecRegistries.fromRegistries(
            CodecRegistries.fromCodecs( new JsonCodec<>( new TypeRef<MessageData>() {}, md -> md.id, id -> id ) ),
            mongoClient.getCodecRegistry()
        );
        this.collection = mongoClient
            .getCollection( collectionName, MessageData.class )
            .withCodecRegistry( codecRegistry );
    }

    /**
     * {@code _id} = {@link Message#id}: a duplicate is ignored.
     */
    @Override
    public void add( Message message ) {
        try {
            collection.insertOne( new MessageData( message.id, message ) );
        } catch( MongoWriteException e ) {
            if( e.getError().getCategory() != ErrorCategory.DUPLICATE_KEY ) throw e;
            log.debug( "message {} is already queued", message.id );
        }
    }

    @Override
    public void update( Message message ) {
        collection.replaceOne( Filters.eq( "_id", message.id ), new MessageData( message.id, message ) );
    }

    @Override
    public int size() {
        return ( int ) collection.countDocuments();
    }

    @Override
    public Iterator<Message> iterator() {
        MongoCursor<MessageData> iterator = collection.find().iterator();
        return new Iterator<>() {
            MessageData messageData;

            @Override
            public boolean hasNext() {
                return iterator.hasNext();
            }

            @Override
            public Message next() {
                messageData = iterator.next();
                // documents written before Message.id existed have a random _id
                messageData.message.id = messageData.id;
                return messageData.message;
            }

            @Override
            public void remove() {
                collection.deleteOne( Filters.eq( "_id", messageData.id ) );
            }
        };
    }
}
