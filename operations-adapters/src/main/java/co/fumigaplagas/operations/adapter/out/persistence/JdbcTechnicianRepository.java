package co.fumigaplagas.operations.adapter.out.persistence;

import co.fumigaplagas.operations.application.port.out.TechnicianRepository;
import co.fumigaplagas.operations.domain.model.License;
import co.fumigaplagas.operations.domain.model.Technician;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/** Esquema operations. */
public class JdbcTechnicianRepository implements TechnicianRepository {
    private static final RowMapper<Technician> TECH = (rs, i) -> new Technician(rs.getObject("id", UUID.class),
            rs.getString("code"), rs.getString("full_name"), rs.getString("document"), rs.getString("phone"),
            rs.getString("email"), rs.getString("zone"), rs.getInt("daily_capacity"));
    private static final RowMapper<License> LICENSE = (rs, i) -> new License(rs.getObject("id", UUID.class),
            rs.getObject("technician_id", UUID.class), rs.getString("number"), rs.getString("issuer"),
            rs.getDate("issued_on").toLocalDate(), rs.getDate("expires_on").toLocalDate());

    private final JdbcTemplate jdbc;

    public JdbcTechnicianRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public int maxCodeNumber() {
        Integer max = jdbc.queryForObject("SELECT max(CAST(substring(code FROM 5) AS int)) FROM operations.technician", Integer.class);
        return max == null ? 400 : max;
    }

    @Override
    public boolean existsByDocument(String document) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM operations.technician WHERE document = ?)", Boolean.class, document));
    }

    @Override
    public void insert(Technician t) {
        jdbc.update("""
                INSERT INTO operations.technician (id, code, full_name, document, phone, email, zone, daily_capacity)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
                t.id(), t.code(), t.fullName(), t.document(), t.phone(), t.email(), t.zone(), t.dailyCapacity());
    }

    @Override
    public Optional<Technician> findById(UUID id) {
        return jdbc.query("SELECT * FROM operations.technician WHERE id = ?", TECH, id).stream().findFirst();
    }

    @Override
    public List<Technician> findAll() {
        return jdbc.query("SELECT * FROM operations.technician ORDER BY code", TECH);
    }

    @Override
    public void insertLicense(License l) {
        jdbc.update("""
                INSERT INTO operations.license (id, technician_id, number, issuer, issued_on, expires_on)
                VALUES (?, ?, ?, ?, ?, ?)""",
                l.id(), l.technicianId(), l.number(), l.issuer(), l.issuedOn(), l.expiresOn());
    }

    @Override
    public Optional<License> currentLicense(UUID technicianId) {
        return jdbc.query("SELECT * FROM operations.license WHERE technician_id = ? ORDER BY expires_on DESC LIMIT 1",
                LICENSE, technicianId).stream().findFirst();
    }
}
