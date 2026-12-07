package oap.http.pniov3;

import org.testng.annotations.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

public class PnioControllerTest {
    @Test( timeOut = 30_000 )
    public void closeWaitsForRunningVirtualThreads() throws Exception {
        CountDownLatch started = new CountDownLatch( 1 );
        AtomicBoolean finished = new AtomicBoolean();

        PnioController controller = new PnioController( 1, 10 );
        controller.pushTask( task( () -> {
            started.countDown();
            sleep( 500 );
            finished.set( true );
        } ), _ -> {}, true );
        assertThat( started.await( 5, TimeUnit.SECONDS ) ).isTrue();

        controller.close();

        assertThat( finished ).isTrue();
        assertThat( controller.forkJoinPool.isShutdown() ).isTrue();
    }

    @Test( timeOut = 30_000 )
    public void parkedVirtualThreadIsNotStrandedAfterCloseTimeout() throws Exception {
        CountDownLatch started = new CountDownLatch( 1 );
        CountDownLatch finished = new CountDownLatch( 1 );

        PnioController controller = new PnioController( 1, 10 );
        controller.closeTimeout = 100;
        controller.pushTask( task( () -> {
            started.countDown();
            sleep( 1_000 );
            finished.countDown();
        } ), _ -> {}, true );
        assertThat( started.await( 5, TimeUnit.SECONDS ) ).isTrue();

        controller.close();

        // the scheduler stays up, so the sleeping virtual thread is resumed
        assertThat( controller.forkJoinPool.isShutdown() ).isFalse();
        assertThat( finished.await( 10, TimeUnit.SECONDS ) ).isTrue();
    }

    @Test( timeOut = 30_000 )
    public void rejectsAfterClose() {
        AtomicBoolean ran = new AtomicBoolean();
        AtomicBoolean rejected = new AtomicBoolean();

        PnioController controller = new PnioController( 1, 10 );
        controller.close();
        controller.pushTask( task( () -> ran.set( true ) ), _ -> rejected.set( true ), true );

        assertThat( rejected ).isTrue();
        assertThat( ran ).isFalse();
    }

    private static PnioWorkerTask<TestState, ComputeTask<TestState>> task( Runnable body ) {
        return new PnioWorkerTask<>( null, null ) {
            @Override
            protected void run() {
                body.run();
            }
        };
    }

    private static void sleep( long millis ) {
        try {
            Thread.sleep( millis );
        } catch( InterruptedException e ) {
            Thread.currentThread().interrupt();
        }
    }
}
