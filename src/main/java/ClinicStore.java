import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.sqlite.SQLiteErrorCode;
import org.sqlite.SQLiteException;

// AI assistance: OpenAI Codex generated the SQLite migration, queries, and booking operations. Claude for some comments.
/**
 * Data-access layer. Stores patients, doctors and appointments in a SQLite database file (clinic.db) and
 * enforces the clinic's booking rules.
 *
 * Every method opens its own short-lived connection, so the methods are safe to call from the app's
 * background database thread.
 */
final class ClinicStore {
    // Rows shown per page in lists. Queries fetch PAGE_SIZE + 1 rows so the screen can tell whether a "Next"
    // page exists.
    static final int PAGE_SIZE = 25;
    // Capacity limits for the clinic.
    private static final int MAX_PATIENTS = 500;
    private static final int MAX_APPOINTMENTS = 2_000;
    // Maximum size of the database file (50 MB).
    private static final int MAX_DATABASE_BYTES = 50_000_000;
    // Reusable SQL condition for searching patients. ?1 is the search text. An empty search matches everyone;
    // otherwise it matches the exact patient ID, any part of "first last" (ignoring case), or, if the text is
    // at least 4 characters, part of the phone number.
    private static final String PATIENT_MATCH = """
            (?1 = '' OR CAST(p.id AS TEXT) = ?1
              OR instr(lower(p.first_name || ' ' || p.last_name), lower(?1)) > 0
              OR (length(?1) >= 4 AND instr(p.phone, ?1) > 0))
            """;

    /**
     * Which appointments to show in the schedule table (one value per tab in the window).
     */
    enum AppointmentView {
        UPCOMING, PAST, CANCELLED, ALL
    }

    // JDBC connection string, e.g. "jdbc:sqlite:/path/to/clinic.db".
    private final String url;
    // Where "now" comes from. Unit tests pass a fixed clock so results don't depend on the real time.
    private final Clock clock;

    /**
     * Creates a store for the given database file, using the real system clock.
     */
    ClinicStore(Path database) {
        this(database, Clock.systemDefaultZone());
    }

    /**
     * Creates a store with a specific clock (used by the unit tests).
     */
    ClinicStore(Path database, Clock clock) {
        this.url = "jdbc:sqlite:" + database.toAbsolutePath();
        this.clock = clock;
    }

    /**
     * Creates the tables if needed, upgrades an older database, adds the three default doctors, and returns
     * the doctor list.
     *
     * Everything runs in one transaction: if any step fails, closing the connection rolls it all back.
     *
     * @throws IllegalStateException if there are more than 50 doctors or more than 10 specialties
     */
    List<Doctor> initialize() throws SQLException {
        try (Connection connection = open(); Statement statement = connection.createStatement()) {
            // Lock the database for writing until COMMIT.
            statement.execute("BEGIN IMMEDIATE");
            // Patients table. The CHECK rules reject blank names and addresses, and phone numbers that aren't
            // exactly 10 digits. STRICT makes SQLite enforce the column types.
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS patients (
                        id INTEGER PRIMARY KEY,
                        first_name TEXT NOT NULL CHECK (length(trim(first_name)) > 0),
                        last_name TEXT NOT NULL CHECK (length(trim(last_name)) > 0),
                        phone TEXT NOT NULL CHECK (length(phone) = 10 AND phone NOT GLOB '*[^0-9]*'),
                        address TEXT NOT NULL CHECK (length(trim(address)) > 0)
                    ) STRICT
                    """);
            // Doctors table.
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS doctors (
                        id INTEGER PRIMARY KEY,
                        name TEXT NOT NULL,
                        specialty TEXT NOT NULL
                    ) STRICT
                    """);
            // Create or upgrade the appointments table (see migrateAppointments below).
            migrateAppointments(statement);
            // Add the three default doctors. ON CONFLICT DO NOTHING skips any that already exist.
            statement.executeUpdate("""
                    INSERT INTO doctors (id, name, specialty) VALUES
                        (1, 'Dr. Smith', 'Family Medicine'),
                        (2, 'Dr. Brown', 'Cardiology'),
                        (3, 'Dr. Lee', 'Pediatrics')
                    ON CONFLICT (id) DO NOTHING
                    """);
            // Read the doctors back. LIMIT 51 is enough to detect "more than 50".
            List<Doctor> doctors = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery(
                    "SELECT id, name, specialty FROM doctors ORDER BY id LIMIT 51")) {
                while (rows.next()) {
                    doctors.add(readDoctor(rows, 1));
                }
            }
            // Check against the clinic's limits.
            if (doctors.size() > 50 || doctors.stream().map(Doctor::getSpecialty).distinct().count() > 10) {
                throw new IllegalStateException("The doctor roster exceeds the clinic's capacity.");
            }
            statement.execute("COMMIT");
            return doctors;
        }
    }

    /**
     * Brings the appointments table up to schema version 1.
     *
     * SQLite's "user_version" setting records the version: 0 means a new or older database, 1 means current.
     * An older appointments table (which has no cancelled column) is copied into the new table and then
     * deleted.
     */
    private static void migrateAppointments(Statement statement) throws SQLException {
        int version;
        try (ResultSet rows = statement.executeQuery("PRAGMA user_version")) {
            rows.next();
            version = rows.getInt(1);
        }
        // Already up to date: nothing to do.
        if (version == 1) {
            return;
        }
        // Unknown (newer) version: stop rather than risk damaging the data.
        if (version != 0) {
            throw new IllegalStateException("This database was created by a different version of the app.");
        }

        // Is there an older appointments table already?
        boolean legacy;
        try (ResultSet rows = statement.executeQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'appointments'")) {
            legacy = rows.next();
        }
        // Move the old table aside so its rows can be copied over.
        if (legacy) {
            statement.executeUpdate("ALTER TABLE appointments RENAME TO appointments_v0");
        }
        // New appointments table. Times are stored as minutes since midnight. The CHECK rules only allow real
        // Monday-to-Friday dates, start times from 8:00 AM (480) up to before 4:00 PM (960) on the half hour,
        // and cancelled = 0 or 1.
        statement.executeUpdate("""
                CREATE TABLE appointments (
                    id INTEGER PRIMARY KEY,
                    patient_id INTEGER NOT NULL REFERENCES patients(id),
                    doctor_id INTEGER NOT NULL REFERENCES doctors(id),
                    day TEXT NOT NULL CHECK (
                        length(day) = 10 AND day IS date(day, '+0 days')
                        AND strftime('%w', day) IN ('1', '2', '3', '4', '5')
                    ),
                    start_minute INTEGER NOT NULL CHECK (
                        start_minute >= 480 AND start_minute < 960 AND start_minute % 30 = 0
                    ),
                    cancelled INTEGER NOT NULL DEFAULT 0 CHECK (cancelled IN (0, 1))
                ) STRICT
                """);
        // Copy the old appointments in (they become not cancelled), then delete the old table.
        if (legacy) {
            statement.executeUpdate("""
                    INSERT INTO appointments (id, patient_id, doctor_id, day, start_minute)
                    SELECT id, patient_id, doctor_id, day, start_minute FROM appointments_v0
                    """);
            statement.executeUpdate("DROP TABLE appointments_v0");
        }
        // Prevents double-booking: a doctor can have only one active (not cancelled) appointment per day and
        // time.
        statement.executeUpdate("""
                CREATE UNIQUE INDEX active_doctor_slot ON appointments (doctor_id, day, start_minute)
                WHERE cancelled = 0
                """);
        // Speeds up listing appointments by status and date.
        statement.executeUpdate("""
                CREATE INDEX appointment_schedule ON appointments (cancelled, day, start_minute, id)
                """);
        // Record that the database is now at version 1.
        statement.execute("PRAGMA user_version = 1");
    }

    /**
     * Returns one page of patients matching the search text, sorted by last name, then first name.
     *
     * Returns up to PAGE_SIZE + 1 rows so the caller can tell whether there's another page.
     *
     * @param search name, ID or phone text (blank means everyone)
     * @param offset how many rows to skip (page index × PAGE_SIZE)
     */
    List<Patient> patients(String search, int offset) throws SQLException {
        String sql = "SELECT p.id, p.first_name, p.last_name, p.phone, p.address FROM patients p WHERE "
                + PATIENT_MATCH + " ORDER BY p.last_name COLLATE NOCASE, p.first_name COLLATE NOCASE, p.id"
                + " LIMIT ?2 OFFSET ?3";
        try (Connection connection = open(); PreparedStatement query = connection.prepareStatement(sql)) {
            query.setString(1, search.strip());
            query.setInt(2, PAGE_SIZE + 1);
            query.setInt(3, offset);
            List<Patient> patients = new ArrayList<>();
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    patients.add(readPatient(rows, 1));
                }
            }
            return patients;
        }
    }

    /**
     * Adds a new patient and returns it with its new database ID.
     *
     * The INSERT ... SELECT ... WHERE form only inserts the row if the clinic has fewer than 500 patients.
     *
     * @throws IllegalStateException if the clinic is full
     */
    Patient createPatient(String firstName, String lastName, String phone, String address) throws SQLException {
        try (Connection connection = open();
             PreparedStatement insert = connection.prepareStatement("""
                     INSERT INTO patients (first_name, last_name, phone, address)
                     SELECT ?, ?, ?, ? WHERE (SELECT COUNT(*) FROM patients) < ?
                     RETURNING id
                     """)) {
            setPatientFields(insert, firstName, lastName, phone, address);
            insert.setInt(5, MAX_PATIENTS);
            try (ResultSet rows = insert.executeQuery()) {
                if (!rows.next()) {
                    throw new IllegalStateException("The clinic has reached its 500-patient capacity.");
                }
                return new Patient(rows.getInt(1), firstName, lastName, phone, address);
            }
        }
    }

    /**
     * Saves changes to an existing patient's profile and returns the updated patient.
     *
     * @throws IllegalStateException if the patient no longer exists
     */
    Patient updatePatient(int id, String firstName, String lastName, String phone, String address)
            throws SQLException {
        try (Connection connection = open();
             PreparedStatement update = connection.prepareStatement("""
                     UPDATE patients SET first_name = ?, last_name = ?, phone = ?, address = ?
                     WHERE id = ?
                     """)) {
            setPatientFields(update, firstName, lastName, phone, address);
            update.setInt(5, id);
            if (update.executeUpdate() == 0) {
                throw new IllegalStateException("That patient profile no longer exists.");
            }
            return new Patient(id, firstName, lastName, phone, address);
        }
    }

    /**
     * Returns one page of appointments for the schedule table.
     *
     * @param view which tab is selected (upcoming, past, cancelled or all)
     * @param doctorId show only this doctor's appointments, or 0 for all doctors
     * @param search patient name, ID or phone filter
     * @param offset rows to skip, for paging
     */
    List<Appointment> appointments(AppointmentView view, int doctorId, String search, int offset)
            throws SQLException {
        // Extra condition for the chosen tab. ?3 and ?4 are today's date and the current minute, so "(day,
        // start_minute) > (?3, ?4)" means "later than now".
        String status = switch (view) {
            case UPCOMING -> "a.cancelled = 0 AND (a.day, a.start_minute) > (?3, ?4)";
            case PAST -> "a.cancelled = 0 AND (a.day, a.start_minute) <= (?3, ?4)";
            case CANCELLED -> "a.cancelled = 1";
            case ALL -> "1";
        };
        // Upcoming appointments are listed soonest first; the other tabs show the most recent first.
        String order = view == AppointmentView.UPCOMING ? "a.day, a.start_minute, a.id"
                : "a.day DESC, a.start_minute DESC, a.id DESC";
        // Join each appointment with its patient and doctor so complete objects can be built.
        String sql = """
                SELECT a.id, a.day, a.start_minute, p.id, p.first_name, p.last_name, p.phone, p.address,
                       d.id, d.name, d.specialty, a.cancelled
                FROM appointments a
                JOIN patients p ON p.id = a.patient_id
                JOIN doctors d ON d.id = a.doctor_id
                WHERE (?2 = 0 OR d.id = ?2) AND
                """ + PATIENT_MATCH + " AND " + status + " ORDER BY " + order + " LIMIT ?5 OFFSET ?6";
        LocalDateTime now = LocalDateTime.now(clock);
        try (Connection connection = open(); PreparedStatement query = connection.prepareStatement(sql)) {
            query.setString(1, search.strip());
            query.setInt(2, doctorId);
            if (view == AppointmentView.UPCOMING || view == AppointmentView.PAST) {
                setMoment(query, 3, now);
            }
            query.setInt(5, PAGE_SIZE + 1);
            query.setInt(6, offset);
            List<Appointment> appointments = new ArrayList<>();
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    // Columns: 1 = appointment ID, 2 = day, 3 = start minute, 4-8 = patient, 9-11 = doctor,
                    // 12 = cancelled.
                    appointments.add(new Appointment(rows.getInt(1), readPatient(rows, 4), readDoctor(rows, 9),
                            LocalDate.parse(rows.getString(2)), fromMinute(rows.getInt(3)), rows.getBoolean(12)));
                }
            }
            return appointments;
        }
    }

    /**
     * Returns the times a doctor already has booked on a date (cancelled appointments don't count).
     *
     * @param editingId the appointment being rescheduled, which is skipped so its own slot shows as free (0
     * when booking a new appointment)
     */
    List<LocalTime> bookedTimes(int doctorId, LocalDate date, int editingId) throws SQLException {
        try (Connection connection = open();
             PreparedStatement query = connection.prepareStatement("""
                     SELECT start_minute FROM appointments
                     WHERE doctor_id = ? AND day = ? AND id <> ? AND cancelled = 0
                     ORDER BY start_minute
                     """)) {
            query.setInt(1, doctorId);
            query.setString(2, date.toString());
            query.setInt(3, editingId);
            List<LocalTime> times = new ArrayList<>();
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    times.add(fromMinute(rows.getInt(1)));
                }
            }
            return times;
        }
    }

    /**
     * Books a new appointment.
     *
     * @throws IllegalArgumentException if the time isn't a valid future clinic slot
     * @throws IllegalStateException if the doctor is already booked then, or the clinic has reached 2,000
     * appointments
     */
    void book(int patientId, int doctorId, LocalDate date, LocalTime time) throws SQLException {
        // Check the rules in Java first so the user gets a clear message.
        requireFutureSlot(date, time, LocalDateTime.now(clock));
        try (Connection connection = open();
             PreparedStatement write = connection.prepareStatement("""
                     INSERT INTO appointments (patient_id, doctor_id, day, start_minute)
                     SELECT ?, ?, ?, ? WHERE (SELECT COUNT(*) FROM appointments) < ?
                     """)) {
            write.setInt(1, patientId);
            write.setInt(2, doctorId);
            setMoment(write, 3, date.atTime(time));
            write.setInt(5, MAX_APPOINTMENTS);
            if (write.executeUpdate() == 0) {
                throw new IllegalStateException("The clinic has reached its 2,000-appointment capacity.");
            }
        // The unique index rejected the row, which means that slot is already taken.
        } catch (SQLiteException error) {
            throw bookingConflict(error);
        }
    }

    /**
     * Moves an upcoming appointment to a new doctor, date or time.
     *
     * The WHERE clause also checks that the appointment still matches what the user saw and is still
     * upcoming, so an out-of-date screen can't change the wrong data.
     */
    void reschedule(Appointment existing, int doctorId, LocalDate date, LocalTime time) throws SQLException {
        LocalDateTime now = LocalDateTime.now(clock);
        requireFutureSlot(date, time, now);
        try (Connection connection = open();
             PreparedStatement write = connection.prepareStatement("""
                     UPDATE appointments SET doctor_id = ?, day = ?, start_minute = ?
                     WHERE id = ? AND patient_id = ? AND doctor_id = ? AND day = ? AND start_minute = ?
                       AND cancelled = 0 AND (day, start_minute) > (?, ?)
                     """)) {
            write.setInt(1, doctorId);
            setMoment(write, 2, date.atTime(time));
            changeUpcoming(write, 4, existing, now);
        } catch (SQLiteException error) {
            throw bookingConflict(error);
        }
    }

    /**
     * Marks an upcoming appointment as cancelled. It stays in the database for history, and its time slot
     * becomes free again.
     *
     * Uses the same "still matches and still upcoming" check as reschedule().
     */
    void cancel(Appointment existing) throws SQLException {
        try (Connection connection = open();
             PreparedStatement write = connection.prepareStatement("""
                     UPDATE appointments SET cancelled = 1
                     WHERE id = ? AND patient_id = ? AND doctor_id = ? AND day = ? AND start_minute = ?
                       AND cancelled = 0 AND (day, start_minute) > (?, ?)
                     """)) {
            changeUpcoming(write, 1, existing, LocalDateTime.now(clock));
        }
    }

    /**
     * Throws an exception if the date and time aren't one of that day's clinic slots or aren't in the future.
     */
    private static void requireFutureSlot(LocalDate date, LocalTime time, LocalDateTime now) {
        if (!Appointment.slotsOn(date).contains(time) || !date.atTime(time).isAfter(now)) {
            throw new IllegalArgumentException("Choose a future half-hour slot during clinic hours.");
        }
    }

    /**
     * Fills in the "which appointment, and is it still upcoming?" parameters shared by reschedule() and
     * cancel(), then runs the update.
     *
     * @param index position of the first of these parameters in the SQL
     * @throws IllegalStateException if no row matched (the appointment changed or has already started)
     */
    private static void changeUpcoming(PreparedStatement write, int index, Appointment existing, LocalDateTime now)
            throws SQLException {
        write.setInt(index, existing.getId());
        write.setInt(index + 1, existing.getPatient().getId());
        write.setInt(index + 2, existing.getDoctor().getId());
        setMoment(write, index + 3, existing.getDate().atTime(existing.getTime()));
        setMoment(write, index + 5, now);
        if (write.executeUpdate() == 0) {
            throw new IllegalStateException("This appointment changed or is no longer upcoming. Refresh the list.");
        }
    }

    /**
     * Turns a unique-constraint error (a double booking) into a friendly IllegalStateException. Any other
     * database error is returned unchanged so the caller can re-throw it.
     */
    private static SQLException bookingConflict(SQLiteException error) {
        if (error.getResultCode() == SQLiteErrorCode.SQLITE_CONSTRAINT_UNIQUE) {
            throw new IllegalStateException("This doctor is already booked at that date and time.", error);
        }
        return error;
    }

    /**
     * Sets two SQL parameters from a date and time: the date as "YYYY-MM-DD" at {@code index}, and the
     * minutes since midnight at {@code index + 1}.
     */
    private static void setMoment(PreparedStatement statement, int index, LocalDateTime moment)
            throws SQLException {
        statement.setString(index, moment.toLocalDate().toString());
        statement.setInt(index + 1, moment.getHour() * 60 + moment.getMinute());
    }

    /**
     * Opens a new database connection with the app's settings: wait up to 2 seconds if the database is
     * locked, enforce foreign keys, and cap the file at 50 MB.
     *
     * If any setup step fails, the connection is closed again before the error is passed on.
     */
    private Connection open() throws SQLException {
        Connection connection = DriverManager.getConnection(url);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout = 2000");
            statement.execute("PRAGMA foreign_keys = ON");
            // Convert the 50 MB limit into a number of database pages.
            int pageLimit;
            try (ResultSet rows = statement.executeQuery("PRAGMA page_size")) {
                rows.next();
                pageLimit = MAX_DATABASE_BYTES / rows.getInt(1);
            }
            try (ResultSet rows = statement.executeQuery("PRAGMA max_page_count = " + pageLimit)) {
                rows.next();
                if (rows.getInt(1) > pageLimit) {
                    throw new SQLException("The clinic database exceeds 50 MB.");
                }
            }
            return connection;
        // Setup failed: close the connection so it isn't left open.
        } catch (SQLException error) {
            try {
                connection.close();
            } catch (SQLException closeError) {
                error.addSuppressed(closeError);
            }
            throw error;
        }
    }

    /**
     * Sets parameters 1-4 of a statement to the patient's first name, last name, phone and address.
     */
    private static void setPatientFields(PreparedStatement statement, String firstName, String lastName,
                                         String phone, String address) throws SQLException {
        statement.setString(1, firstName);
        statement.setString(2, lastName);
        statement.setString(3, phone);
        statement.setString(4, address);
    }

    /**
     * Builds a Patient from 5 result columns in a row, starting at column {@code first}.
     */
    private static Patient readPatient(ResultSet rows, int first) throws SQLException {
        return new Patient(rows.getInt(first), rows.getString(first + 1), rows.getString(first + 2),
                rows.getString(first + 3), rows.getString(first + 4));
    }

    /**
     * Builds a Doctor from 3 result columns in a row, starting at column {@code first}.
     */
    private static Doctor readDoctor(ResultSet rows, int first) throws SQLException {
        return new Doctor(rows.getInt(first), rows.getString(first + 1), rows.getString(first + 2));
    }

    /**
     * Converts minutes since midnight (e.g. 570) into a time (9:30).
     */
    private static LocalTime fromMinute(int minute) {
        return LocalTime.of(minute / 60, minute % 60);
    }
}
