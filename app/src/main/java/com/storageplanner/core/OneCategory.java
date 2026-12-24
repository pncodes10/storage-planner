package com.storageplanner.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tags saved as "id=value" words by 4.6.1 or earlier, when a picture had two categories (category: the app's own,
 * mirage_category: Mirage's), as today's tags with one category: the same choice as PhotoCategory.settle, made from the
 * words alone, and the tags that follow from it (ID document, date in the picture, document scene). Rows that never had
 * Mirage's category, and rows of today, stay as they are. tools/learner-lab/one_category.py does the same for the
 * datasets on the computer; OneCategoryTest compares the two on every row there is.
 */
public final class OneCategory {
    private OneCategory() {}

    private static final String OWN = "category=", MIRAGE = "mirage_category=", FACES = "faces=", OBJECT = "mirage_objects=", ID_DOC = "id_document=",
            DATE = "date_in_picture=", SINCE = "days_since_date_in_picture=", SCENE = "scene=";
    /** Categories that come from words read in the picture: only these can carry a date from it. */
    private static final Set<String> FROM_TEXT = new HashSet<String>(Arrays.asList(PhotoCategory.RECEIPT, PhotoCategory.BILL, PhotoCategory.DOCUMENT,
            PhotoCategory.PAYMENT, PhotoCategory.OTP, PhotoCategory.TICKET, PhotoCategory.CHAT, PhotoCategory.GREETING, PhotoCategory.ID));

    public static String[] of(String[] tags) {
        String own = null, c = null;
        boolean face = false, named = false;
        for (String t : tags) {
            if (t.startsWith(OWN)) own = t.substring(OWN.length());
            else if (t.startsWith(MIRAGE)) c = t.substring(MIRAGE.length());
            else if (t.startsWith(FACES)) face = !t.equals("faces=0");
            else if (t.startsWith(OBJECT)) named |= PhotoCategory.namesPerson(t.substring(OBJECT.length()));
        }
        if (c == null) return tags;
        if (PhotoCategory.PEOPLE.equals(c) && !face && !named) c = PhotoCategory.PHOTO;
        else if (PhotoCategory.PHOTO.equals(c) && face) c = PhotoCategory.PEOPLE;
        else if (PhotoCategory.QR.equals(c) && PhotoCategory.paper(own)) c = own;
        boolean id = PhotoCategory.ID.equals(c) || PhotoCategory.ID.equals(own), paper = Scene.document(c), dated = FROM_TEXT.contains(c), scene = false;
        List<String> out = new ArrayList<String>(tags.length);
        if (own == null) out.add(OWN + c);
        for (String t : tags) {
            if (t.startsWith(MIRAGE)) continue;
            if (t.startsWith(OWN)) t = OWN + c;
            else if (t.startsWith(ID_DOC) && id) t = ID_DOC + "yes";
            else if (t.startsWith(DATE) && !dated) t = DATE + "no";
            else if (t.startsWith(SINCE) && !dated) continue;
            else if (t.startsWith(SCENE)) {
                if (!paper && t.equals(SCENE + Scene.DOCUMENT)) continue;           // what else it shows is not known
                if (paper) t = SCENE + Scene.DOCUMENT;
                scene = true;
            }
            out.add(t);
        }
        if (paper && !scene) out.add(SCENE + Scene.DOCUMENT);
        return out.toArray(new String[0]);
    }
}
