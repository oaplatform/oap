/*
 * The MIT License (MIT)
 *
 * Copyright (c) Open Application Platform Authors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package oap.mail.mongo;

import oap.mail.MailQueue;
import oap.mail.Message;
import oap.mail.test.MessageAssertion;
import oap.storage.mongo.MongoFixture;
import oap.testng.Fixtures;
import oap.testng.SystemTimerFixture;
import oap.util.Dates;
import oap.util.Lists;
import org.bson.Document;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.testng.annotations.Test;

import static oap.mail.test.MessagesAssertion.assertMessages;
import static oap.util.function.Functions.empty.accept;
import static oap.util.function.Functions.empty.reject;
import static org.assertj.core.api.Assertions.assertThat;

public class MailQueueMongoTest extends Fixtures {
    private final MongoFixture mongoFixture;

    public MailQueueMongoTest() {
        mongoFixture = fixture( new MongoFixture() );
        fixture( new SystemTimerFixture() );
    }

    @Test
    public void persist() {
        MailQueue queue = prepareQueue();
        queue.processing( reject() );
        assertThat( mongoFixture.client().getCollection( "mails" ).countDocuments() ).isEqualTo( 2 );
        MailQueue queue2 = new MailQueue( new MailQueuePersistenceMongo( mongoFixture.client(), "mails" ) );
        assertMessages( queue2.messages() )
            .hasSize( 2 )
            .bySubject( "subj1", MessageAssertion::assertMessage )
            .bySubject( "subj2", MessageAssertion::assertMessage );

        queue2.processing( accept() );
        assertMessages( queue2.messages() ).isEmpty();
        MailQueue queue3 = new MailQueue( new MailQueuePersistenceMongo( mongoFixture.client(), "mails" ) );
        assertMessages( queue3.messages() ).isEmpty();
    }

    @Test
    public void idempotentAdd() {
        MailQueuePersistenceMongo persistence = new MailQueuePersistenceMongo( mongoFixture.client(), "mails" );
        Message message = new Message( "subj", "body", Lists.empty() );
        persistence.add( message );
        persistence.add( message );

        assertThat( persistence.size() ).isEqualTo( 1 );
        assertThat( new MailQueuePersistenceMongo( mongoFixture.client(), "mails" ) )
            .extracting( m -> m.id )
            .containsExactly( message.id );
    }

    @Test
    public void updateSurvivesRestart() {
        DateTime nextAttempt = new DateTime( 2026, 12, 7, 10, 1, DateTimeZone.UTC );
        MailQueuePersistenceMongo persistence = new MailQueuePersistenceMongo( mongoFixture.client(), "mails" );
        Message message = new Message( "subj", "body", Lists.empty() );
        message.plainText = "plain";
        message.headers.put( "X-Campaign", "c1" );
        persistence.add( message );

        message.attempts = 2;
        message.nextAttempt = nextAttempt;
        persistence.update( message );

        MailQueuePersistenceMongo restarted = new MailQueuePersistenceMongo( mongoFixture.client(), "mails" );
        assertThat( restarted ).singleElement().satisfies( m -> {
            assertThat( m.id ).isEqualTo( message.id );
            assertThat( m.attempts ).isEqualTo( 2 );
            assertThat( m.nextAttempt.getMillis() ).isEqualTo( nextAttempt.getMillis() );
            assertThat( m.plainText ).isEqualTo( "plain" );
            assertThat( m.headers ).containsEntry( "X-Campaign", "c1" );
        } );
    }

    @Test
    public void legacyDocument() {
        mongoFixture.client().getCollection( "mails" ).insertOne( Document.parse( """
            { "_id": "legacy-id", "id": "legacy-id", "message": { "subject": "old", "body": "body" } }
            """ ) );

        MailQueuePersistenceMongo persistence = new MailQueuePersistenceMongo( mongoFixture.client(), "mails" );
        Message message = persistence.iterator().next();
        assertThat( message.id ).isEqualTo( "legacy-id" );
        assertThat( message.subject ).isEqualTo( "old" );
        assertThat( message.attempts ).isZero();
        assertThat( message.nextAttempt ).isNull();

        message.attempts = 1;
        persistence.update( message );
        assertThat( new MailQueuePersistenceMongo( mongoFixture.client(), "mails" ).iterator().next().attempts ).isEqualTo( 1 );

        new MailQueue( persistence ).processing( accept() );
        assertThat( persistence.size() ).isZero();
    }

    private MailQueue prepareQueue() {
        MailQueue queue = new MailQueue( new MailQueuePersistenceMongo( mongoFixture.client(), "mails" ) );
        queue.add( new Message( "subj1", "body", Lists.empty() ) );
        queue.add( new Message( "subj2", "body", Lists.empty() ) );
        Message message = new Message( "subj3", "body", Lists.empty() );
        message.created = DateTime.now().minus( Dates.w( 3 ) );
        queue.add( message );
        return queue;
    }
}
