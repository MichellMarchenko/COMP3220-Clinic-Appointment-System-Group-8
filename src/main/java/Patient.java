// A Paitent's profile 
//ID is assigned by the database when the paitent is added
public class Patient {

    private int id;                 // Automatic Database ID
    private String firstName;
    private String lastName;
    private String phone;           // 10-digit phone number, checked by database
    private String address;

    // Patient object with the given details
    public Patient(int id, String firstName, String lastName,
                   String phone, String address) {

        this.id = id;
        this.firstName = firstName;
        this.lastName = lastName;
        this.phone = phone;
        this.address = address;
    }

    // Getters
    public int getId() {
        return id;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public String getPhone() {
        return phone;
    }

    public String getAddress() {
        return address;
    }

    // Setters
    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    // AI assistance: OpenAI Codex updated the label shown in the JavaFX picker.
    @Override
    public String toString() {
        return firstName + " " + lastName + " · Patient #" + id;
    }
}
