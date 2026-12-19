package com.tibaready.app.data.demo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.tibaready.app.data.model.StructuredNote;

import org.junit.Test;

public class DemoNoteStructurerTest {

    private static final String NOTES = "Delivered 40 minutes ago and bleeding heavily. "
            + "Third pregnancy, attended ANC four times. "
            + "BP 88/52, pulse 124. Oxytocin given.";

    @Test
    public void sortsSentencesIntoTheBackendsThreeHeadings() {
        StructuredNote note = DemoNoteStructurer.structure(NOTES);

        assertTrue(note.situation.contains("bleeding heavily"));
        assertTrue(note.background.contains("ANC"));
        assertTrue(note.observations.contains("BP 88/52"));
        assertFalse(note.situation.contains("BP 88/52"));
    }

    @Test
    public void isLabelledAsDemoOutputNeverAsAi() {
        StructuredNote note = DemoNoteStructurer.structure(NOTES);

        assertEquals(StructuredNote.SOURCE_DEMO, note.generatedBy);
        assertTrue(note.isDemo());
    }

    @Test
    public void listsWhatTheNotesDoNotMention() {
        StructuredNote note = DemoNoteStructurer.structure("Heavy bleeding after delivery.");

        assertTrue(note.missingFields.contains("Blood pressure"));
        assertTrue(note.missingFields.contains("Pulse"));
        assertFalse(DemoNoteStructurer.structure(NOTES).missingFields.contains("Blood pressure"));
    }

    @Test
    public void doesNotInventAKiswahiliSummary() {
        StructuredNote note = DemoNoteStructurer.structure(NOTES);

        assertEquals(NOTES, note.summaryEn);
        assertNull(note.summarySw);
    }

    @Test
    public void addsNothingThatWasNotInTheNotes() {
        StructuredNote note = DemoNoteStructurer.structure(NOTES);
        String all = note.situation + " " + note.background + " " + note.observations;

        for (String word : all.split("\\s+")) {
            assertTrue(word, NOTES.contains(word));
        }
    }

    @Test
    public void emptyNotesGiveAnEmptyNote() {
        assertTrue(DemoNoteStructurer.structure(null).isEmpty());
        assertTrue(DemoNoteStructurer.structure("   ").isEmpty());
    }
}
