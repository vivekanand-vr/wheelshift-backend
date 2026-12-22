package com.wheelshiftpro.mapper;

import com.wheelshiftpro.dto.response.VehicleSummaryResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.entity.Motorcycle;
import com.wheelshiftpro.entity.MotorcycleModel;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.utils.FileUrlBuilder;

/**
 * Builds the vehicle summary of records linked to a car or a motorcycle. Lists stay cheap because the lazy
 * vehicles and models are loaded in batches ({@code hibernate.default_batch_fetch_size}).
 */
public final class VehicleSummaries {

    private VehicleSummaries() {
    }

    /** The summary of whichever vehicle is set; null when the record has none. */
    public static VehicleSummaryResponse of(Car car, Motorcycle motorcycle) {
        if (car != null) {
            return of(car);
        }
        return motorcycle != null ? of(motorcycle) : null;
    }

    private static VehicleSummaryResponse of(Car car) {
        CarModel model = car.getCarModel();
        return VehicleSummaryResponse.builder()
                .type(VehicleType.CAR)
                .id(car.getId())
                .vinNumber(car.getVinNumber())
                .registrationNumber(car.getRegistrationNumber())
                .make(model != null ? model.getMake() : null)
                .model(model != null ? model.getModel() : null)
                .variant(model != null ? model.getVariant() : null)
                .year(car.getYear())
                .color(car.getColor())
                .sellingPrice(car.getSellingPrice())
                .status(car.getStatus() != null ? car.getStatus().name() : null)
                .primaryImageUrl(FileUrlBuilder.buildFileUrl(car.getPrimaryImageId()))
                .build();
    }

    private static VehicleSummaryResponse of(Motorcycle motorcycle) {
        MotorcycleModel model = motorcycle.getMotorcycleModel();
        return VehicleSummaryResponse.builder()
                .type(VehicleType.MOTORCYCLE)
                .id(motorcycle.getId())
                .vinNumber(motorcycle.getVinNumber())
                .registrationNumber(motorcycle.getRegistrationNumber())
                .make(model != null ? model.getMake() : null)
                .model(model != null ? model.getModel() : null)
                .variant(model != null ? model.getVariant() : null)
                .year(motorcycle.getManufactureYear())
                .color(motorcycle.getColor())
                .sellingPrice(motorcycle.getSellingPrice())
                .status(motorcycle.getStatus() != null ? motorcycle.getStatus().name() : null)
                .primaryImageUrl(FileUrlBuilder.buildFileUrl(motorcycle.getPrimaryImageId()))
                .build();
    }
}
