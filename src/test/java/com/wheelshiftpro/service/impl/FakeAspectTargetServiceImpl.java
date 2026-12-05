package com.wheelshiftpro.service.impl;

/**
 * Test double living in the real service-impl package so the dashboard cache-eviction pointcut
 * ({@code com.wheelshiftpro.service.impl.*ServiceImpl}) matches it. Not a Spring bean.
 */
public class FakeAspectTargetServiceImpl {

    public String createThing() {
        return "created";
    }

    public String createThingFailing() {
        throw new IllegalStateException("boom");
    }

    public void updateThing() {
    }

    public void deleteThing() {
    }

    public void moveThing() {
    }

    public void assignThing() {
    }

    public void cancelThing() {
    }

    public void convertThing() {
    }

    public void expireThings() {
    }

    public void markDone() {
    }

    public String getThing() {
        return "thing";
    }

    public String searchThings() {
        return "things";
    }
}
