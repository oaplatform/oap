package oap.application.remote;

import oap.application.Kernel;
import oap.application.ModuleItem;
import oap.application.ServiceKernelListener;
import oap.application.ServiceTree;
import oap.reflect.Reflection;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class RemoteLocationExt extends RemoteLocation implements ServiceKernelListener {
    @Override
    public Object newInstance( Kernel kernel, ServiceTree retModules, ModuleItem.ServiceItem serviceItem, Reflection reflect ) {
        return RemoteInvocationHandler.proxy( serviceItem.getModuleName() + ":" + serviceItem.serviceName, this, reflect.underlying );
    }

    @Override
    public List<String> validate( ModuleItem.ServiceItem serviceItem ) {
        List<String> errors = new ArrayList<>();
        if( url == null ) {
            errors.add( "remote.url == null: service " + serviceItem.toString() );
        }

        String codecName = codec != null ? codec : JavaRemoteCodec.NAME;
        Optional<RemoteCodec> remoteCodec = RemoteCodecs.find( codecName );
        if( remoteCodec.isEmpty() ) {
            errors.add( RemoteCodecs.notFoundMessage( codecName ) + ": service " + serviceItem );
        } else if( remoteCodec.get() != RemoteCodecs.JAVA ) {
            for( String error : remoteCodec.get().validate( serviceItem.getReflection().underlying ) ) {
                errors.add( error + ": service " + serviceItem );
            }
        }

        return errors;
    }
}
