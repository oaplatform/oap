package oap.http.pniov3;

import oap.http.Http;
import oap.http.client.OapHttpClient;
import oap.http.server.nio.NioHttpServer;
import oap.testng.Fixtures;
import oap.util.Dates;
import org.eclipse.jetty.client.HttpClient;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static oap.http.test.HttpAsserts.assertGet;
import static org.assertj.core.api.Assertions.assertThat;

public class PnioServerTest extends Fixtures {
    private final PortFixture fixture;

    public PnioServerTest() {
        fixture = fixture( new PortFixture() );
    }

    @Test( timeOut = 60_000 )
    public void testRequestUndertow() throws Exception {
        int port = fixture.definePort( "test" );

        // no try-with-resources: ExecutorService.close() waits for the tasks without a time limit
        ExecutorService threadPoolExecutor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            try( HttpClient httpClient = OapHttpClient.customHttpClient().maxConnectionsPerDestination( 2000 ).build() ) {
                httpClient.start();

                AtomicInteger errorCount = new AtomicInteger();
                AtomicInteger okCount = new AtomicInteger();

                try( NioHttpServer pnioServer = new NioHttpServer( new NioHttpServer.DefaultPort( port ) ) ) {
                    pnioServer.ioThreads = Runtime.getRuntime().availableProcessors();
                    pnioServer.bind( "/pnio", exchange -> {
                        exchange.setStatusCode( 204 );
                        exchange.endExchange();
                    } );
                    pnioServer.start();

                    long start = System.currentTimeMillis();

                    List<Future<?>> futures = new ArrayList<>();
                    for( int i = 0; i < 20; i++ ) {
                        futures.add( threadPoolExecutor.submit( () -> {
                            try {
                                assertGet( httpClient, "http://localhost:" + port + "/pnio?trace=true", Map.of(), Map.of() )
                                    .hasCode( Http.StatusCode.NO_CONTENT );
                                okCount.incrementAndGet();
                            } catch( Exception e ) {
                                errorCount.incrementAndGet();
                            }
                        } ) );
                    }
                    // the requests complete while the server is up
                    for( Future<?> future : futures ) future.get( 30, TimeUnit.SECONDS );

                    System.out.println( "ok " + okCount.get() + " error " + errorCount.get() + " duration " + Dates.durationToString( System.currentTimeMillis() - start ) );
                    assertThat( okCount.get() ).isEqualTo( 20 );
                }

                for( int i = 0; i < 20; i++ ) {
                    try {
                        assertGet( httpClient, "http://localhost:" + port + "/pnio?trace=true", Map.of(), Map.of() )
                            .hasCode( Http.StatusCode.NO_CONTENT );
                        okCount.incrementAndGet();
                    } catch( Exception e ) {
                        errorCount.incrementAndGet();
                    }
                }
            }
        } finally {
            threadPoolExecutor.shutdownNow();
            assertThat( threadPoolExecutor.awaitTermination( 20, TimeUnit.SECONDS ) ).isTrue();
        }
    }
}
