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
package oap.mail;

import oap.mail.test.MessageAssertion;
import oap.testng.Fixtures;
import oap.testng.SystemTimerFixture;
import oap.testng.TestDirectoryFixture;
import oap.util.Dates;
import oap.util.Lists;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import org.testng.annotations.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static oap.mail.test.MessagesAssertion.assertMessages;
import static oap.util.function.Functions.empty.accept;
import static oap.util.function.Functions.empty.reject;
import static org.assertj.core.api.Assertions.assertThat;

public class MailQueueTest extends Fixtures {
    private static final DateTime T0 = new DateTime( 2026, 12, 7, 10, 0, DateTimeZone.UTC );
    private final TestDirectoryFixture testDirectoryFixture;

    public MailQueueTest() {
        testDirectoryFixture = fixture( new TestDirectoryFixture() );
        fixture( new SystemTimerFixture() );
    }

    @Test
    public void persist() {
        Path location = testDirectoryFixture.testPath( "queue" );
        MailQueue queue = prepareQueue( location );
        queue.processing( reject() );
        assertThat( location.resolve( "mail.gz" ) ).exists();
        MailQueue queue2 = new MailQueue( new MailQueuePersistenceFile( location ) );
        assertMessages( queue2.messages() )
            .hasSize( 2 )
            .bySubject( "subj1", MessageAssertion::assertMessage )
            .bySubject( "subj2", MessageAssertion::assertMessage );

        queue2.processing( accept() );
        assertMessages( queue2.messages() ).isEmpty();
        MailQueue queue3 = new MailQueue( new MailQueuePersistenceFile( location ) );
        assertMessages( queue3.messages() ).isEmpty();
    }

    @Test
    public void sent() {
        Dates.setTimeFixed( T0.getMillis() );
        MailQueue queue = new MailQueue( new MailQueuePersistenceMemory() );
        ScriptedTransport transport = new ScriptedTransport();
        RecordingListener listener = new RecordingListener();

        try( Mailman mailman = mailman( transport, queue, listener ) ) {
            Message message = message( "subj" );
            queue.add( message );

            mailman.processing();

            assertThat( queue.size() ).isZero();
            assertThat( transport.sent ).containsExactly( message.id );
            assertThat( listener.events ).containsExactly( "sent " + message.id + " 250 OK queued as Q1" );
        }
    }

    @Test
    public void backoff() {
        Dates.setTimeFixed( T0.getMillis() );
        MailQueue queue = new MailQueue( new MailQueuePersistenceMemory() );
        ScriptedTransport transport = new ScriptedTransport();
        transport.fail = new MailException( "451 try later" );
        RecordingListener listener = new RecordingListener();

        try( Mailman mailman = mailman( transport, queue, listener ) ) {
            mailman.maxRetryPeriod = Dates.m( 5 );
            Message message = message( "subj" );
            queue.add( message );

            mailman.processing();
            assertThat( message.attempts ).isEqualTo( 1 );
            assertThat( message.nextAttempt ).isEqualTo( T0.plusMinutes( 1 ) );

            mailman.processing(); // not due yet
            assertThat( message.attempts ).isEqualTo( 1 );
            assertThat( transport.calls ).isEqualTo( 1 );

            Dates.incFixed( Dates.m( 1 ) );
            mailman.processing();
            assertThat( message.attempts ).isEqualTo( 2 );
            assertThat( message.nextAttempt ).isEqualTo( T0.plusMinutes( 1 + 2 ) );

            Dates.incFixed( Dates.m( 2 ) );
            mailman.processing();
            assertThat( message.attempts ).isEqualTo( 3 );
            assertThat( message.nextAttempt ).isEqualTo( T0.plusMinutes( 1 + 2 + 4 ) );

            Dates.incFixed( Dates.m( 4 ) );
            mailman.processing();
            assertThat( message.attempts ).isEqualTo( 4 );
            assertThat( message.nextAttempt ).isEqualTo( T0.plusMinutes( 1 + 2 + 4 + 5 ) ); // capped at maxRetryPeriod

            assertThat( queue.size() ).isEqualTo( 1 );
            assertThat( listener.events ).containsExactly(
                "retrying " + message.id + " 1",
                "retrying " + message.id + " 2",
                "retrying " + message.id + " 3",
                "retrying " + message.id + " 4" );
        }
    }

    @Test
    public void permanentFailureIsDropped() {
        Dates.setTimeFixed( T0.getMillis() );
        MailQueue queue = new MailQueue( new MailQueuePersistenceMemory() );
        ScriptedTransport transport = new ScriptedTransport();
        transport.fail = new MailException( "550 no such user", true );
        RecordingListener listener = new RecordingListener();

        try( Mailman mailman = mailman( transport, queue, listener ) ) {
            Message message = message( "subj" );
            queue.add( message );

            mailman.processing();

            assertThat( queue.size() ).isZero();
            assertThat( message.attempts ).isEqualTo( 1 );
            assertThat( listener.events ).containsExactly( "failed " + message.id + " 550 no such user" );
        }
    }

    @Test
    public void maxAttempts() {
        Dates.setTimeFixed( T0.getMillis() );
        MailQueue queue = new MailQueue( new MailQueuePersistenceMemory() );
        ScriptedTransport transport = new ScriptedTransport();
        transport.fail = new MailException( "451 try later" );
        RecordingListener listener = new RecordingListener();

        try( Mailman mailman = mailman( transport, queue, listener ) ) {
            mailman.maxAttempts = 2;
            Message message = message( "subj" );
            queue.add( message );

            mailman.processing();
            assertThat( queue.size() ).isEqualTo( 1 );

            Dates.incFixed( Dates.m( 1 ) );
            mailman.processing();
            assertThat( queue.size() ).isZero();
            assertThat( transport.calls ).isEqualTo( 2 );
            assertThat( listener.events ).containsExactly(
                "retrying " + message.id + " 1",
                "failed " + message.id + " 451 try later" );
        }
    }

    @Test
    public void expiredIsDropped() {
        Dates.setTimeFixed( T0.getMillis() );
        MailQueue queue = new MailQueue( new MailQueuePersistenceMemory() );
        queue.brokenMessageTTL = Dates.h( 1 );
        ScriptedTransport transport = new ScriptedTransport();
        transport.fail = new MailException( "451 try later" );
        RecordingListener listener = new RecordingListener();

        try( Mailman mailman = mailman( transport, queue, listener ) ) {
            Message message = message( "subj" );
            queue.add( message );

            Dates.incFixed( Dates.h( 2 ) );
            mailman.processing();

            assertThat( queue.size() ).isZero();
            assertThat( listener.events ).containsExactly( "failed " + message.id + " 451 try later" );
        }
    }

    @Test
    public void listenerExceptionDoesNotBreakTheQueue() {
        Dates.setTimeFixed( T0.getMillis() );
        MailQueue queue = new MailQueue( new MailQueuePersistenceMemory() );
        ScriptedTransport transport = new ScriptedTransport();

        try( Mailman mailman = mailman( transport, queue, new MailListener() {
            @Override
            public void sent( Message message, String serverResponse ) {
                throw new IllegalStateException( "listener" );
            }
        } ) ) {
            queue.add( message( "subj1" ) );
            queue.add( message( "subj2" ) );

            mailman.processing();

            assertThat( queue.size() ).isZero();
            assertThat( transport.sent ).hasSize( 2 );
        }
    }

    @Test
    public void idempotentAddMemory() {
        MailQueue queue = new MailQueue( new MailQueuePersistenceMemory() );
        Message message = message( "subj" );
        queue.add( message );
        queue.add( message );

        assertThat( queue.size() ).isEqualTo( 1 );
    }

    @Test
    public void idempotentAddFile() {
        Path location = testDirectoryFixture.testPath( "queue" );
        MailQueue queue = new MailQueue( new MailQueuePersistenceFile( location ) );
        Message message = message( "subj" );
        queue.add( message );
        queue.add( message );
        assertThat( queue.size() ).isEqualTo( 1 );

        MailQueue restarted = new MailQueue( new MailQueuePersistenceFile( location ) );
        restarted.add( message );
        assertThat( restarted.size() ).isEqualTo( 1 );
        assertThat( restarted.messages() ).extracting( m -> m.id ).containsExactly( message.id );
    }

    @Test
    public void fileRetryStateSurvivesRestart() {
        Dates.setTimeFixed( T0.getMillis() );
        Path location = testDirectoryFixture.testPath( "queue" );
        MailQueue queue = new MailQueue( new MailQueuePersistenceFile( location ) );
        ScriptedTransport transport = new ScriptedTransport();
        transport.fail = new MailException( "451 try later" );

        Message message = message( "subj" );
        message.replyTo.add( new MailAddress( "reply@example.com" ) );
        message.headers.put( "X-Campaign", "c1" );
        message.plainText = "plain";
        try( Mailman mailman = mailman( transport, queue, new RecordingListener() ) ) {
            queue.add( message );
            mailman.processing();
        }

        MailQueue restarted = new MailQueue( new MailQueuePersistenceFile( location ) );
        assertThat( restarted.messages() ).singleElement().satisfies( m -> {
            assertThat( m.id ).isEqualTo( message.id );
            assertThat( m.attempts ).isEqualTo( 1 );
            assertThat( m.nextAttempt.getMillis() ).isEqualTo( T0.plusMinutes( 1 ).getMillis() );
            assertThat( m.plainText ).isEqualTo( "plain" );
            assertThat( m.replyTo ).containsExactly( new MailAddress( "reply@example.com" ) );
            assertThat( m.headers ).containsEntry( "X-Campaign", "c1" );
        } );
    }

    @Test
    public void toStringHasNoRecipientsAndNoBody() {
        Message message = message( "subj" );
        message.body = "secret body";

        assertThat( message.toString() )
            .contains( message.id )
            .doesNotContain( "to@example.com" )
            .doesNotContain( "secret body" );
    }

    private static Mailman mailman( Transport transport, MailQueue queue, MailListener listener ) {
        Mailman mailman = new Mailman( transport, queue, Dates.m( 1 ) );
        mailman.listeners.add( listener );
        return mailman;
    }

    private static Message message( String subject ) {
        Message message = new Message( subject, "body", Lists.empty() );
        message.from = new MailAddress( "from@example.com" );
        message.to.add( new MailAddress( "to@example.com" ) );
        return message;
    }

    private MailQueue prepareQueue( Path location ) {
        MailQueue queue = new MailQueue( new MailQueuePersistenceFile( location ) );
        queue.add( new Message( "subj1", "body", Lists.empty() ) );
        queue.add( new Message( "subj2", "body", Lists.empty() ) );
        Message message = new Message( "subj3", "body", Lists.empty() );
        message.created = DateTime.now().minus( Dates.w( 3 ) );
        queue.add( message );
        return queue;
    }

    private static class ScriptedTransport implements Transport {
        final List<String> sent = new ArrayList<>();
        RuntimeException fail;
        int calls;

        @Override
        public void send( Message message ) {
            deliver( message );
        }

        @Override
        public String deliver( Message message ) {
            calls++;
            if( fail != null ) throw fail;
            sent.add( message.id );
            return "250 OK queued as Q" + sent.size();
        }
    }

    private static class RecordingListener implements MailListener {
        final List<String> events = new ArrayList<>();

        @Override
        public void sent( Message message, String serverResponse ) {
            events.add( "sent " + message.id + " " + serverResponse );
        }

        @Override
        public void retrying( Message message, Exception exception ) {
            events.add( "retrying " + message.id + " " + message.attempts );
        }

        @Override
        public void failed( Message message, Exception exception ) {
            events.add( "failed " + message.id + " " + exception.getMessage() );
        }
    }
}
