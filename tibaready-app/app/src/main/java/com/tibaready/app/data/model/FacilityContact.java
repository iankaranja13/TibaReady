package com.tibaready.app.data.model;

import java.io.Serializable;

/** A named contact person at a facility. */
public class FacilityContact implements Serializable {

    private static final long serialVersionUID = 1L;

    public String id;
    public String contactRole;
    public String fullName;
    public String phone;
    public boolean isActive = true;
}
