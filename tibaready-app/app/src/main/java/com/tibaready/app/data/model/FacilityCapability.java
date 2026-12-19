package com.tibaready.app.data.model;

import java.io.Serializable;

/** A capability a facility has declared, and whether the county has verified it. */
public class FacilityCapability implements Serializable {

    private static final long serialVersionUID = 1L;

    public static final String VERIFIED = "verified";

    public String capability;
    public boolean declared = true;
    public String verificationStatus;

    public boolean isVerified() {
        return declared && VERIFIED.equals(verificationStatus);
    }
}
