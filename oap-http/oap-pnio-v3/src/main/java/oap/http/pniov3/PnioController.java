package oap.http.pniov3;

import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Tags;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import oap.io.Closeables;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

@Slf4j
public class PnioController implements AutoCloseable {
    private static final VarHandle scheduler;
    private static final MethodHandle carrierThread;

    static {
        try {
            MethodHandles.Lookup caller = MethodHandles.lookup();

            Class<?> aClass = Class.forName( "java.lang.ThreadBuilders$VirtualThreadBuilder" );
            Field field = aClass.getDeclaredField( "scheduler" );
            field.setAccessible( true );
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn( aClass, caller );
            scheduler = lookup.findVarHandle( aClass, "scheduler", Executor.class );

            aClass = Class.forName( "jdk.internal.misc.CarrierThread" );
            Constructor<?> constructor = aClass.getDeclaredConstructor( ForkJoinPool.class );
            constructor.setAccessible( true );
            lookup = MethodHandles.privateLookupIn( aClass, caller );
            carrierThread = lookup.findConstructor( aClass, MethodType.methodType( void.class, ForkJoinPool.class ) );
        } catch( ClassNotFoundException | IllegalAccessException | NoSuchFieldException | NoSuchMethodException e ) {
            throw new RuntimeException( e );
        }
    }

    public final int maxThreads;
    final ForkJoinPool forkJoinPool;
    /**
     * Virtual threads started on {@link #forkJoinPool} and not finished yet.
     */
    private final AtomicInteger threadCounter = new AtomicInteger();
    public volatile boolean done;
    /**
     * How long {@link #close()} waits for the running virtual threads, ms.
     */
    public long closeTimeout = 60_000;

    public PnioController( int parallelism, double maxThreadsMultiplicator ) {
        this( getForkJoinPoolParallelism( parallelism ), ( int ) ( getForkJoinPoolParallelism( parallelism ) * maxThreadsMultiplicator ) );
    }

    public PnioController( int parallelism, int maxThreads ) {
        int forkJoinPoolParallelism = getForkJoinPoolParallelism( parallelism );

        // ForkJoinPool#MAX_CAP = 0x7fff
        forkJoinPool = new ForkJoinPool( forkJoinPoolParallelism, new ForkJoinPool.ForkJoinWorkerThreadFactory() {
            @SneakyThrows
            @Override
            public ForkJoinWorkerThread newThread( ForkJoinPool pool ) {
                return ( ForkJoinWorkerThread ) carrierThread.invokeWithArguments( pool );
            }
        }, ( t, e ) -> log.error( e.getMessage(), e ),
            true, 0, 0x7fff, forkJoinPoolParallelism, null, 60_000L, TimeUnit.MILLISECONDS );
        this.maxThreads = maxThreads;

        Metrics.gauge( "pnio_controller", Tags.of( "type", "QueuedTask" ), this, _ -> forkJoinPool.getQueuedTaskCount() );
        Metrics.gauge( "pnio_controller", Tags.of( "type", "ActiveThread" ), this, _ -> forkJoinPool.getActiveThreadCount() );
        Metrics.gauge( "pnio_controller", Tags.of( "type", "RunningThread" ), this, _ -> forkJoinPool.getRunningThreadCount() );
        Metrics.gauge( "pnio_controller", Tags.of( "type", "QueuedSubmission" ), this, _ -> forkJoinPool.getQueuedSubmissionCount() );
        Metrics.gauge( "pnio_controller", Tags.of( "type", "Steal" ), this, _ -> forkJoinPool.getStealCount() );
        Metrics.gauge( "pnio_controller", Tags.of( "type", "RequestQueue" ), this, _ -> threadCounter.get() );
    }

    private static int getForkJoinPoolParallelism( int parallelism ) {
        int forkJoinPoolParallelism;
        if( parallelism > 0 ) {
            forkJoinPoolParallelism = parallelism;
        } else {
            forkJoinPoolParallelism = Runtime.getRuntime().availableProcessors() - parallelism;
        }
        return forkJoinPoolParallelism;
    }

    /**
     * Rejects new tasks, waits up to {@link #closeTimeout} for the running virtual threads, then shuts the scheduler down.
     * <p>
     * A virtual thread that is parked (sleep, I/O, lock, monitor) when its scheduler is shut down can never be resumed:
     * the JDK fails to resubmit it ({@code RejectedExecutionException} in {@code VirtualThread-unblocker}) and the thread
     * is lost together with the monitors and locks it holds, which can hang unrelated threads. So if virtual threads are
     * still running after {@link #closeTimeout}, the scheduler is not shut down: its idle carrier threads exit after
     * the keep-alive time.
     */
    @Override
    public void close() {
        done = true;

        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos( closeTimeout );
        while( threadCounter.get() > 0 && System.nanoTime() - deadline < 0 ) {
            try {
                Thread.sleep( 10 );
            } catch( InterruptedException e ) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        int running = threadCounter.get();
        if( running > 0 ) {
            log.warn( "{} virtual thread(s) still running after {} ms: the scheduler is not shut down", running, closeTimeout );
            return;
        }

        Closeables.close( forkJoinPool );
    }

    public void pushTask( PnioWorkerTask<?, ?> task, Consumer<PnioWorkerTask<?, ?>> rejected, boolean important ) {
        if( !important ) {
            if( maxThreads < threadCounter.get() ) {
                rejected.accept( task );
                return;
            }
        }

        // counted before the start and before the done check: close() sets done and then reads the counter,
        // so either close() waits for this thread or this thread sees done
        threadCounter.incrementAndGet();
        if( done ) {
            threadCounter.decrementAndGet();
            rejected.accept( task );
            return;
        }
        try {
            Thread.Builder.OfVirtual ofVirtual = Thread.ofVirtual();
            scheduler.set( ofVirtual, forkJoinPool );
            ofVirtual.start( () -> {
                try {
                    task.run();
                } finally {
                    threadCounter.decrementAndGet();
                }
            } );
        } catch( RejectedExecutionException e ) {
            threadCounter.decrementAndGet();
            rejected.accept( task );
        }
    }
}
