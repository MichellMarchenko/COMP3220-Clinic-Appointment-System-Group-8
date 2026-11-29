// Doctor at the clinic. Doctors are fixed records from database
public class Doctor {

    private int id;             // Database ID
    private String name;
    private String specialty;   // Medicine specialty

    // Creates a doctor with a given ID, name, and specialty
    public Doctor(int id, String name, String specialty) {
        this.id = id;
        this.name = name;
        this.specialty = specialty;
    }

    // Getters
    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getSpecialty() {
        return specialty;
    }

    // AI assistance: OpenAI Codex updated the label shown in the JavaFX picker.
    @Override
    // Text shown in the doctor dropdown
    public String toString() {
        return name + " — " + specialty;
    }
}
