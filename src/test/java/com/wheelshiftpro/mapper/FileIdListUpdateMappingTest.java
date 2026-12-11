package com.wheelshiftpro.mapper;

import com.wheelshiftpro.dto.request.CarInspectionRequest;
import com.wheelshiftpro.dto.request.CarRequest;
import com.wheelshiftpro.dto.request.ClientRequest;
import com.wheelshiftpro.dto.request.EventRequest;
import com.wheelshiftpro.dto.request.FinancialTransactionRequest;
import com.wheelshiftpro.dto.request.InquiryRequest;
import com.wheelshiftpro.dto.request.MotorcycleInspectionRequest;
import com.wheelshiftpro.dto.request.MotorcycleRequest;
import com.wheelshiftpro.dto.request.ReservationRequest;
import com.wheelshiftpro.dto.request.SaleRequest;
import com.wheelshiftpro.dto.request.TaskRequest;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarInspection;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.entity.FinancialTransaction;
import com.wheelshiftpro.entity.Inquiry;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleInspection;
import com.wheelshiftpro.entity.Reservation;
import com.wheelshiftpro.entity.Sale;
import com.wheelshiftpro.entity.Task;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mapstruct.factory.Mappers;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue 016: a PUT that leaves a file-id list out must keep the stored ids; {@code []} clears them; a new list
 * replaces them. Runs against the real generated mappers.
 */
@DisplayName("updateEntityFromRequest: file-id lists")
class FileIdListUpdateMappingTest {

    private static final String STORED = "f1,f2";

    /** One file-id list of one mapper. */
    record Case<R, E>(String name, Supplier<R> request, Supplier<E> entity, BiConsumer<R, E> update,
                      BiConsumer<R, List<String>> setRequestIds, BiConsumer<E, String> setStored,
                      Function<E, String> stored) {

        void run(List<String> ids, String expected) {
            R req = request.get();
            if (ids != null) {
                setRequestIds.accept(req, ids);
            }
            E target = entity.get();
            setStored.accept(target, STORED);
            update.accept(req, target);
            assertThat(stored.apply(target)).as(name + " with " + ids).isEqualTo(expected);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<Case<?, ?>> cases() {
        CarMapper car = Mappers.getMapper(CarMapper.class);
        MotorcycleMapper motorcycle = Mappers.getMapper(MotorcycleMapper.class);
        ClientMapper client = Mappers.getMapper(ClientMapper.class);
        InquiryMapper inquiry = Mappers.getMapper(InquiryMapper.class);
        ReservationMapper reservation = Mappers.getMapper(ReservationMapper.class);
        SaleMapper sale = Mappers.getMapper(SaleMapper.class);
        FinancialTransactionMapper transaction = Mappers.getMapper(FinancialTransactionMapper.class);
        TaskMapper task = Mappers.getMapper(TaskMapper.class);
        EventMapper event = Mappers.getMapper(EventMapper.class);
        CarInspectionMapper carInspection = Mappers.getMapper(CarInspectionMapper.class);
        MotorcycleInspectionMapper motorcycleInspection = Mappers.getMapper(MotorcycleInspectionMapper.class);

        return Stream.of(
                new Case<>("car gallery", CarRequest::new, Car::new, car::updateEntityFromRequest,
                        CarRequest::setGalleryImageIds, Car::setGalleryImageIds, Car::getGalleryImageIds),
                new Case<>("car documents", CarRequest::new, Car::new, car::updateEntityFromRequest,
                        CarRequest::setDocumentFileIds, Car::setDocumentFileIds, Car::getDocumentFileIds),
                new Case<>("motorcycle gallery", MotorcycleRequest::new, Motorcycle::new,
                        motorcycle::updateEntityFromRequest, MotorcycleRequest::setGalleryImageIds,
                        Motorcycle::setGalleryImageIds, Motorcycle::getGalleryImageIds),
                new Case<>("motorcycle documents", MotorcycleRequest::new, Motorcycle::new,
                        motorcycle::updateEntityFromRequest, MotorcycleRequest::setDocumentFileIds,
                        Motorcycle::setDocumentFileIds, Motorcycle::getDocumentFileIds),
                new Case<>("client documents", ClientRequest::new, Client::new, client::updateEntityFromRequest,
                        ClientRequest::setDocumentFileIds, Client::setDocumentFileIds, Client::getDocumentFileIds),
                new Case<>("inquiry attachments", InquiryRequest::new, Inquiry::new, inquiry::updateEntityFromRequest,
                        InquiryRequest::setAttachmentFileIds, Inquiry::setAttachmentFileIds,
                        Inquiry::getAttachmentFileIds),
                new Case<>("reservation documents", ReservationRequest::new, Reservation::new,
                        reservation::updateEntityFromRequest, ReservationRequest::setReservationDocumentIds,
                        Reservation::setReservationDocumentIds, Reservation::getReservationDocumentIds),
                new Case<>("sale documents", SaleRequest::new, Sale::new, sale::updateEntityFromRequest,
                        SaleRequest::setSaleDocumentIds, Sale::setSaleDocumentIds, Sale::getSaleDocumentIds),
                new Case<>("transaction files", FinancialTransactionRequest::new, FinancialTransaction::new,
                        transaction::updateEntityFromRequest, FinancialTransactionRequest::setTransactionFileIds,
                        FinancialTransaction::setTransactionFileIds, FinancialTransaction::getTransactionFileIds),
                new Case<>("task attachments", TaskRequest::new, Task::new, task::updateEntityFromRequest,
                        TaskRequest::setAttachmentFileIds, Task::setAttachmentFileIds, Task::getAttachmentFileIds),
                new Case<>("event attachments", EventRequest::new, Event::new, event::updateEntityFromRequest,
                        EventRequest::setAttachmentFileIds, Event::setAttachmentFileIds, Event::getAttachmentFileIds),
                new Case<>("car inspection images", CarInspectionRequest::new, CarInspection::new,
                        carInspection::updateEntityFromRequest, CarInspectionRequest::setInspectionImageIds,
                        CarInspection::setInspectionImageIds, CarInspection::getInspectionImageIds),
                new Case<>("motorcycle inspection images", MotorcycleInspectionRequest::new,
                        MotorcycleInspection::new, motorcycleInspection::updateEntityFromRequest,
                        MotorcycleInspectionRequest::setInspectionImageIds,
                        MotorcycleInspection::setInspectionImageIds, MotorcycleInspection::getInspectionImageIds));
    }

    @ParameterizedTest(name = "{0}: omitted keeps the stored ids")
    @MethodSource("cases")
    void omitted_keeps(Case<?, ?> c) {
        c.run(null, STORED);
    }

    @ParameterizedTest(name = "{0}: [] clears the ids")
    @MethodSource("cases")
    void empty_clears(Case<?, ?> c) {
        c.run(List.of(), null);
    }

    @ParameterizedTest(name = "{0}: a new list replaces the ids")
    @MethodSource("cases")
    void newList_replaces(Case<?, ?> c) {
        c.run(List.of("f3"), "f3");
    }
}
