package ch.admin.bj.swiyu.core.business.modules.order.domain.event;

import ch.admin.bit.jeap.domainevent.avro.AvroDomainEventBuilder;
import ch.admin.bit.jeap.messaging.avro.AvroMessageBuilderException;
import ch.admin.bj.swiyu.core.business.common.messaging.EventBuilderProperties;
import ch.admin.bj.swiyu.messagetype.ti.OrderSettledPayload;
import ch.admin.bj.swiyu.messagetype.ti.TiOrderSettledEvent;
import java.util.UUID;

public class TiOrderSettledEventBuilder
    extends AvroDomainEventBuilder<TiOrderSettledEventBuilder, TiOrderSettledEvent>
{

    private UUID orderId;
    private boolean isIdempotenceIdOverwritten;

    private TiOrderSettledEventBuilder() {
        super(TiOrderSettledEvent::new);
    }

    public static TiOrderSettledEventBuilder create() {
        return new TiOrderSettledEventBuilder();
    }

    public TiOrderSettledEventBuilder orderId(UUID orderId) {
        this.orderId = orderId;
        return this;
    }

    @Override
    public TiOrderSettledEventBuilder idempotenceId(String idempotenceId) {
        isIdempotenceIdOverwritten = true;
        return super.idempotenceId(idempotenceId);
    }

    @Override
    protected String getServiceName() {
        return EventBuilderProperties.SERVICE_NAME;
    }

    @Override
    protected String getSystemName() {
        return EventBuilderProperties.SYSTEM_NAME;
    }

    @Override
    protected TiOrderSettledEventBuilder self() {
        return this;
    }

    @Override
    public TiOrderSettledEvent build() {
        if (!isIdempotenceIdOverwritten) {
            super.idempotenceId(UUID.randomUUID().toString());
        }
        if (this.orderId == null) {
            throw AvroMessageBuilderException.propertyNull("orderId");
        }
        setPayload(OrderSettledPayload.newBuilder().setOrderId(orderId).build());
        return super.build();
    }
}
