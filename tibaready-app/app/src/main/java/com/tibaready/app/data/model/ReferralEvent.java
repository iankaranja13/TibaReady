package com.tibaready.app.data.model;

/** One entry in a referral's append-only timeline, as returned inside the referral detail. */
public class ReferralEvent {

    public static final String CREATED = "created";
    public static final String SUBMITTED = "submitted";
    public static final String FACILITY_NOTIFIED = "facility_notified";
    public static final String REVIEWED = "reviewed";
    public static final String ACCEPTED = "accepted";
    /** Demo only: the other facilities that were asked have been told another one accepted. */
    public static final String RELEASED = "released";
    public static final String DECLINED = "declined";
    public static final String TRANSFERRED = "transferred";
    public static final String IN_TRANSIT = "in_transit";
    public static final String ARRIVED = "arrived";
    public static final String COMPLETED = "completed";
    public static final String ESCALATED = "escalated";
    public static final String COORDINATION = "coordination";

    public String id;
    public String eventType;
    /** Null for system events such as "facility notified". */
    public String responsibleUserName;
    public String facilityName;
    public String notes;
    public String createdAt;
}
