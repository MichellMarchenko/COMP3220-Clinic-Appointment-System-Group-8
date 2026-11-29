import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

// AI assistance: OpenAI Codex generated the typed fields, slot rules, and cancellation state.

// Represents an appointment between a patient and doctor with a specific date and timeslot.
public final class Appointment {
    // Formats times for display
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("h:mm a", Locale.ROOT);
    // Clinic opening time
    private static final LocalTime OPENING_TIME = LocalTime.of(8, 0);
    // 16 bookable slots during a working day
    private static final List<LocalTime> SLOTS = IntStream.range(0, 16)
            .mapToObj(index -> OPENING_TIME.plusMinutes(30L * index))
            .toList();

    // Database ID
    private final int id;
    private final Patient patient;
    private final Doctor doctor;
    private final LocalDate date;
    private final LocalTime time;
    private final boolean cancelled;    // True if cancelled, kept for history

    // Creates a new appointment (not cancelled)
    public Appointment(int id, Patient patient, Doctor doctor, LocalDate date, LocalTime time) {
        this(id, patient, doctor, date, time, false);
    }

    // Constructor for loading an appointment from database
    Appointment(int id, Patient patient, Doctor doctor, LocalDate date, LocalTime time, boolean cancelled) {
        this.id = id;
        this.patient = patient;
        this.doctor = doctor;
        this.date = date;
        this.time = time;
        this.cancelled = cancelled;
    }

    // Getters
    public int getId() {
        return id;
    }

    public Patient getPatient() {
        return patient;
    }

    public Doctor getDoctor() {
        return doctor;
    }

    public LocalDate getDate() {
        return date;
    }

    public LocalTime getTime() {
        return time;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    // True if appointment is not cancelled and starts after the given moment
    public boolean isUpcoming(LocalDateTime now) {
        return !cancelled && date.atTime(time).isAfter(now);
    }

    // Weekday timeslot
    static List<LocalTime> weekdaySlots() {
        return SLOTS;
    }

    // Bookable slots for a given date
    static List<LocalTime> slotsOn(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY ? List.of() : SLOTS;
    }

    // Formats time to text
    static String formatTime(LocalTime time) {
        return TIME_FORMAT.format(time);
    }

    // Summary of appointment
    @Override
    public String toString() {
        return date + " at " + formatTime(time) + " · " + doctor.getName()
                + " · Patient #" + patient.getId();
    }
}
