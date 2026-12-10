package de.kluecki.db.repository;

import de.kluecki.ordinata.security.LeseAbfrage;
import de.kluecki.db.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import de.kluecki.db.model.Inhaltstyp;

public class InhaltstypRepository {

    public List<Inhaltstyp> findAllInhaltstypen() {
        List<Inhaltstyp> liste = new ArrayList<>();

        String sql = LeseAbfrage.INHALTSTYP_ALLE.sql();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                int id = rs.getInt("InhaltstypID");
                String bez = rs.getString("Bezeichnung");

                liste.add(new Inhaltstyp(id, bez));
            }

        } catch (Exception e) {
            de.kluecki.db.Lesefehler.melde(e);   // ORD-REST-04 (ORD-085): sichtbar melden
        }

        return liste;
    }
}