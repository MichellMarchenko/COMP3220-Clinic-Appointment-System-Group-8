public class Doctor {

    private int id;
    private String name;
    private String specialty;

    public Doctor(int id, String name, String specialty) {
        this.id = id;
        this.name = name;
        this.specialty = specialty;
    }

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
    public String toString() {
        return name + " — " + specialty;
    }
}
