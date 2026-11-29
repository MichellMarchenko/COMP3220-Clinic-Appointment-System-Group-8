import javafx.application.Application;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DateCell;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;

// AI assistance: OpenAI Codex generated the scheduling workspace, dialogs, and event handlers. Claude help with comments.
/*
    JavaFX application. Builds the main window and connects inputs to ClinicStore
    - Database runs in a background thread.
*/
public class Main extends Application {
    // Date format for table
    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("EEE, MMM d, uuuu", Locale.CANADA);

    // Stylesheet in src/main/resources/clinic.css
    private static final String STYLESHEET = Main.class.getResource("/clinic.css").toExternalForm();

    // Database file creation in startup folder
    private final ClinicStore store = new ClinicStore(Path.of("clinic.db"));
    // Database background thread to prevent application from freezing
    private final ExecutorService databaseWorker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "clinic-database");
        thread.setDaemon(true); // Closes with application window
        return thread;
    });
    // busy: database task running flag
    private final BooleanProperty busy = new SimpleBooleanProperty();
    // ready: database opened flag
    private final BooleanProperty ready = new SimpleBooleanProperty();
    // editing: rescheduling an existing appointment flag
    private final BooleanProperty editing = new SimpleBooleanProperty();

    // Appointment list controls
    private final Label status = new Label();
    private final Label pageNumber = new Label();
    private final TableView<Appointment> appointmentTable = new TableView<>();
    private final TextField scheduleSearch = new TextField();
    private final ComboBox<String> doctorFilter = new ComboBox<>();
    private final Button previousAppointments = new Button("Previous");
    private final Button nextAppointments = new Button("Next");

    // Booking form controls
    private final Label formTitle = new Label("New appointment");
    private final Label patientName = new Label("No patient selected");
    private final Label patientContact = new Label();
    private final ComboBox<Doctor> doctorChoice = new ComboBox<>();
    private final DatePicker datePicker = new DatePicker();
    private final GridPane slotGrid = new GridPane();
    private final Label slotNote = new Label();
    private final Label formFeedback = new Label();

    /*
        Current screen state
        view: selected tab. doctors: loaded at startup. scheduleQuery: last search text.
        appointmentOffset: rows skipped for the current page.
        fillingForm: true while the code (not the user) fills in the form, so change listeners don't reset it.
        selectedPatient / selectedTime: choices on the booking form.
        appointmentBeingEdited: the appointment being rescheduled, or null when booking a new one.
    */
    private ClinicStore.AppointmentView view = ClinicStore.AppointmentView.UPCOMING;
    private List<Doctor> doctors = List.of();
    private String scheduleQuery = "";
    private int appointmentOffset;
    private boolean fillingForm;
    private Patient selectedPatient;
    private LocalTime selectedTime;
    private Appointment appointmentBeingEdited;

    // Called by JavaFX at startup. Then builds and shows the main window while opening the database
    @Override
    public void start(Stage stage) {
        // Header
        Label title = new Label("Clinic Appointment System");
        title.getStyleClass().add("app-title");
        HBox header = new HBox(title);
        header.getStyleClass().add("app-header");

        // Appointment list on the left. Booking form on the right
        VBox schedule = schedulePane(stage);
        ScrollPane booking = new ScrollPane(bookingPane(stage));
        booking.setFitToWidth(true);
        booking.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        booking.getStyleClass().add("booking-scroll");
        booking.setPrefWidth(344);
        booking.setMinWidth(344);
        HBox workspace = new HBox(schedule, booking);
        HBox.setHgrow(schedule, Priority.ALWAYS);
        // Disable UI signals while a database task runs or if the database isn't opened
        workspace.disableProperty().bind(busy.or(ready.not()));

        // Retry button only appears if the opening the databse fails
        Button retry = new Button("Retry");
        retry.visibleProperty().bind(ready.not().and(busy.not()));
        retry.managedProperty().bind(retry.visibleProperty());
        retry.setOnAction(event -> initializeClinic());
        HBox statusBar = new HBox(10, status, retry);
        statusBar.getStyleClass().add("status-bar");

        // Build the window
        BorderPane root = new BorderPane(workspace, header, null, statusBar, null);
        stage.setTitle("Clinic Appointment System");
        stage.setScene(styledScene(root, 1160, 720));
        stage.setMinWidth(960);
        stage.setMinHeight(650);
        guardCloseWhileBusy(stage);
        stage.show();
        initializeClinic();
    }

    // Builds the left side: view tabs, search and filter row, appointment table, and action and paging buttons.
    private VBox schedulePane(Stage owner) {
        Label title = sectionTitle("Appointments");
        // Switching tabs
        ToggleGroup views = new ToggleGroup();
        HBox tabs = new HBox(4,
                viewTab("Upcoming", ClinicStore.AppointmentView.UPCOMING, views),
                viewTab("Past", ClinicStore.AppointmentView.PAST, views),
                viewTab("Cancelled", ClinicStore.AppointmentView.CANCELLED, views),
                viewTab("All", ClinicStore.AppointmentView.ALL, views));
        
        // Search box
        scheduleSearch.setPromptText("Patient name, ID or phone");
        scheduleSearch.setAccessibleText("Search appointments by patient");
        HBox.setHgrow(scheduleSearch, Priority.ALWAYS);
        Button search = new Button("Search");
        search.setOnAction(event -> searchSchedule());
        scheduleSearch.setOnAction(event -> searchSchedule());

        // Doctor filter
        doctorFilter.setAccessibleText("Filter appointments by doctor");
        doctorFilter.setPrefWidth(156);
        doctorFilter.setOnAction(event -> {
            if (ready.get()) {
                loadAppointments(0, "");
            }
        });
        Button refresh = new Button("Refresh");
        refresh.setOnAction(event -> loadAppointments(appointmentOffset, ""));
        HBox filters = new HBox(8, scheduleSearch, search, doctorFilter, refresh);
        filters.setAlignment(Pos.CENTER_LEFT);

        // Appointment table
        appointmentTable.setAccessibleText("Appointments");
        appointmentTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        appointmentTable.setFixedCellSize(38);
        appointmentTable.setPlaceholder(new Label("No upcoming appointments"));
        appointmentTable.getColumns().addAll(List.of(
                column("Date", 130, appointment -> DISPLAY_DATE.format(appointment.getDate())),
                column("Time", 76, appointment -> Appointment.formatTime(appointment.getTime())),
                column("Patient", 139, appointment -> patientFullName(appointment.getPatient())),
                column("Doctor", 105, appointment -> appointment.getDoctor().getName()),
                column("Status", 76, this::appointmentStatus)));
        VBox.setVgrow(appointmentTable, Priority.ALWAYS);

        // Reschedule and Cancel
        Button reschedule = new Button("Reschedule");
        Button cancel = new Button("Cancel appointment");
        cancel.getStyleClass().add("quiet-danger");
        reschedule.setDisable(true);
        cancel.setDisable(true);
        appointmentTable.getSelectionModel().selectedItemProperty().addListener(
                (observable, before, after) -> updateAppointmentActions(reschedule, cancel));
        editing.addListener((observable, before, after) -> updateAppointmentActions(reschedule, cancel));
        reschedule.setOnAction(event -> beginEdit(appointmentTable.getSelectionModel().getSelectedItem()));
        cancel.setOnAction(event -> confirmCancellation(owner, appointmentTable.getSelectionModel().getSelectedItem()));

        // Paging buttons
        previousAppointments.setDisable(true);
        nextAppointments.setDisable(true);
        previousAppointments.setOnAction(event -> loadAppointments(appointmentOffset - ClinicStore.PAGE_SIZE, ""));
        nextAppointments.setOnAction(event -> loadAppointments(appointmentOffset + ClinicStore.PAGE_SIZE, ""));
        HBox footer = new HBox(8, reschedule, cancel, spacer(), pageNumber,
                previousAppointments, nextAppointments);
        footer.setAlignment(Pos.CENTER_LEFT);
        pageNumber.getStyleClass().add("muted");

        VBox pane = new VBox(12, title, tabs, filters, appointmentTable, footer);
        pane.getStyleClass().add("schedule-pane");
        return pane;
    }

    // Builds the right side: the form for booking a new appointment or rescheduling an existing one.
    private VBox bookingPane(Stage owner) {
        // Summary of patient
        formTitle.getStyleClass().add("section-title");
        patientName.getStyleClass().add("patient-name");
        patientContact.getStyleClass().add("muted");
        patientContact.setWrapText(true);
        patientContact.setManaged(false);
        patientContact.setVisible(false);
        VBox patient = new VBox(3, patientName, patientContact);
        patient.getStyleClass().add("patient-summary");
        // Patient buttons are disabled while rescheduling
        Button findPatient = new Button("Find patient");
        findPatient.disableProperty().bind(editing);
        findPatient.setOnAction(event -> showPatients(owner));
        Button newPatient = new Button("Add patient");
        newPatient.disableProperty().bind(editing);
        newPatient.setOnAction(event -> showPatientEditor(owner, null, saved -> {
            setPatient(saved);
            message(formFeedback, "Patient #" + saved.getId() + " added.", false);
        }));

        // Doctor drop-down
        doctorChoice.setPromptText("Select doctor");
        doctorChoice.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(Doctor doctor, boolean empty) {
                super.updateItem(doctor, empty);
                setText(doctor == null ? doctorChoice.getPromptText() : doctor.toString());
                getStyleClass().remove("muted");
                if (doctor == null) {
                    getStyleClass().add("muted");
                }
            }
        });
        doctorChoice.setMaxWidth(Double.MAX_VALUE);
        // Date picker
        datePicker.setPromptText("Select date");
        datePicker.setMaxWidth(Double.MAX_VALUE);
        datePicker.setEditable(false);
        datePicker.setDayCellFactory(picker -> new DateCell() {
            @Override
            public void updateItem(LocalDate date, boolean empty) {
                super.updateItem(date, empty);
                setDisable(empty || date == null || date.isBefore(LocalDate.now())
                        || Appointment.slotsOn(date).isEmpty());
            }
        });
        // Changing the doctor or the date reloads the available time slots.
        doctorChoice.valueProperty().addListener((observable, before, after) -> changeSlotContext());
        datePicker.valueProperty().addListener((observable, before, after) -> changeSlotContext());

        // Time slot grid: 4 columns of equal width.
        slotGrid.setHgap(6);
        slotGrid.setVgap(6);
        slotGrid.setMinHeight(138);
        for (int i = 0; i < 4; i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(25);
            slotGrid.getColumnConstraints().add(column);
        }
        slotNote.getStyleClass().add("muted");
        slotNote.setWrapText(true);
        showSlots(null, List.of());

        // "Book appointment" button (renamed "Save changes" while rescheduling).
        Button save = new Button("Book appointment");
        save.getStyleClass().add("primary");
        save.setOnAction(event -> saveBooking());
        // "Discard" button, only shown while rescheduling.
        Button discard = new Button("Discard");
        discard.visibleProperty().bind(editing);
        discard.managedProperty().bind(editing);
        discard.setOnAction(event -> {
            clearBooking();
            message(formFeedback, "Changes discarded.", false);
        });
        // Update the form title and save button text when switching between booking and rescheduling.
        editing.addListener((observable, before, after) -> {
            save.setText(after ? "Save changes" : "Book appointment");
            formTitle.setText(after ? "Reschedule" : "New appointment");
        });

        // Lay out the whole form from top to bottom.
        formFeedback.setWrapText(true);
        VBox pane = new VBox(9, formTitle, fieldLabel("Patient", null), patient,
                new HBox(8, findPatient, newPatient), fieldLabel("Doctor", doctorChoice), doctorChoice,
                fieldLabel("Date", datePicker), datePicker, fieldLabel("Time", slotGrid),
                slotNote, slotGrid, new HBox(8, save, discard), formFeedback);
        pane.getStyleClass().add("booking-pane");
        return pane;
    }

    /**
     * Called by JavaFX when the app closes. Stops the background database thread.
     */
    @Override
    public void stop() {
        databaseWorker.shutdown();
    }

    /**
     * Opens the database, fills in the doctor drop-downs, and loads the first page of appointments.
     */
    private void initializeClinic() {
        submit(status, "Opening clinic database…", store::initialize, roster -> {
            doctors = roster;
            doctorChoice.getItems().setAll(doctors);
            doctorFilter.getItems().setAll("All doctors");
            doctors.forEach(doctor -> doctorFilter.getItems().add(doctor.getName()));
            doctorFilter.getSelectionModel().select(0);
            ready.set(true);
            loadAppointments(0, "Clinic ready.");
        });
    }

    /**
     * Creates one view tab. Clicking it switches the table to that view and reloads from page 1.
     */
    private ToggleButton viewTab(String title, ClinicStore.AppointmentView tabView, ToggleGroup group) {
        ToggleButton tab = new ToggleButton(title);
        tab.getStyleClass().add("view-tab");
        tab.setToggleGroup(group);
        tab.setSelected(tabView == view);
        tab.setOnAction(event -> {
            // Keep the tab selected even if it's clicked again (toggle buttons normally switch off on a
            // second click).
            tab.setSelected(true);
            if (tabView != view) {
                view = tabView;
                loadAppointments(0, "");
            }
        });
        return tab;
    }

    /**
     * Saves the search box text and reloads the list from page 1.
     */
    private void searchSchedule() {
        scheduleQuery = scheduleSearch.getText();
        loadAppointments(0, "");
    }

    /**
     * Reloads the appointment table at the given offset.
     *
     * @param offset rows to skip, for paging
     * @param confirmation message to show when done (e.g. "Appointment booked."), or "" for the default
     */
    private void loadAppointments(int offset, String confirmation) {
        loadAppointments(offset, confirmation, () -> {});
    }

    /**
     * Same as above, and also runs {@code loaded} once the table has been refreshed.
     */
    private void loadAppointments(int offset, String confirmation, Runnable loaded) {
        // Filter index 0 is "All doctors"; otherwise look up that doctor's ID.
        int filterIndex = doctorFilter.getSelectionModel().getSelectedIndex();
        int doctorId = filterIndex > 0 ? doctors.get(filterIndex - 1).getId() : 0;
        // Copy the current settings so the background task works with consistent values.
        ClinicStore.AppointmentView requestedView = view;
        String query = scheduleQuery;
        String loading = confirmation.isEmpty() ? "Loading appointments…"
                : confirmation + " Refreshing appointments…";
        submit(status, loading, () -> store.appointments(requestedView, doctorId, query, offset), rows -> {
            // If this page is now empty (e.g. after a cancellation), go back to page 1.
            if (rows.isEmpty() && offset > 0) {
                loadAppointments(0, confirmation, loaded);
                return;
            }
            appointmentOffset = offset;
            appointmentTable.getSelectionModel().clearSelection();
            // Show only PAGE_SIZE rows. The extra row only tells us whether there's a next page.
            appointmentTable.getItems().setAll(page(rows));
            // Message to show when the table is empty.
            String empty = query.isBlank() && doctorId == 0 ? switch (requestedView) {
                case UPCOMING -> "No upcoming appointments";
                case PAST -> "No past appointments";
                case CANCELLED -> "No cancelled appointments";
                case ALL -> "No appointments";
            } : "No matching appointments";
            appointmentTable.setPlaceholder(new Label(empty));
            pageNumber.setText("Page " + (offset / ClinicStore.PAGE_SIZE + 1));
            previousAppointments.setDisable(offset == 0);
            nextAppointments.setDisable(rows.size() <= ClinicStore.PAGE_SIZE);
            message(status, confirmation.isEmpty() ? "Appointments loaded." : confirmation, false);
            loaded.run();
        });
    }

    /**
     * Text for the Status column: Cancelled, Upcoming or Past.
     */
    private String appointmentStatus(Appointment appointment) {
        if (appointment.isCancelled()) {
            return "Cancelled";
        }
        return appointment.isUpcoming(LocalDateTime.now()) ? "Upcoming" : "Past";
    }

    /**
     * Enables Reschedule and Cancel only for a selected upcoming appointment, and only when nothing is
     * already being edited.
     */
    private void updateAppointmentActions(Button reschedule, Button cancel) {
        Appointment selected = appointmentTable.getSelectionModel().getSelectedItem();
        boolean blocked = editing.get() || selected == null || !selected.isUpcoming(LocalDateTime.now());
        reschedule.setDisable(blocked);
        cancel.setDisable(blocked);
    }

    /**
     * Opens the Patients dialog, where you can search, page through, select or edit patient profiles.
     */
    private void showPatients(Stage owner) {
        // Patient table with ID, name and phone columns.
        TableView<Patient> patients = new TableView<>();
        patients.setAccessibleText("Patient directory");
        patients.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        patients.setFixedCellSize(34);
        patients.getColumns().addAll(List.of(
                column("ID", 54, patient -> Integer.toString(patient.getId())),
                column("Name", 200, Main::patientFullName),
                column("Phone", 112, Patient::getPhone)));
        VBox.setVgrow(patients, Priority.ALWAYS);
        // Search row and buttons.
        TextField searchField = new TextField();
        searchField.setPromptText("Name, ID or phone");
        searchField.setAccessibleText("Search patients");
        HBox.setHgrow(searchField, Priority.ALWAYS);
        Button search = new Button("Search");
        Button previous = new Button("Previous");
        Button next = new Button("Next");
        Button select = new Button("Select patient");
        select.getStyleClass().add("primary");
        Button edit = new Button("Edit profile");
        Button close = new Button("Close");
        Label feedback = new Label();
        // Lay out the dialog, and disable it while a database task runs.
        VBox contents = new VBox(10, new HBox(8, searchField, search), patients,
                new HBox(8, select, edit, close, spacer(), previous, next));
        contents.disableProperty().bind(busy);
        VBox.setVgrow(contents, Priority.ALWAYS);
        Stage dialog = dialog(owner, "Patients", new VBox(10, contents, feedback), 610, 430);

        // Runs a search from page 1 with the current text.
        Runnable runSearch = () -> loadPatients(patients, previous, next, feedback, searchField.getText(), 0);
        search.setOnAction(event -> runSearch.run());
        searchField.setOnAction(event -> runSearch.run());
        // Select and Edit need a row to be selected.
        select.disableProperty().bind(patients.getSelectionModel().selectedItemProperty().isNull());
        edit.disableProperty().bind(select.disableProperty());
        // Select: put the chosen patient on the booking form and close the dialog.
        select.setOnAction(event -> {
            setPatient(patients.getSelectionModel().getSelectedItem());
            dialog.close();
        });
        // Remembers whether any profile was edited, so the appointment list can be refreshed on close.
        BooleanProperty profileChanged = new SimpleBooleanProperty();
        // Edit: open the editor. After saving, update the booking form if it shows the same patient, then
        // rerun the search.
        edit.setOnAction(event -> showPatientEditor(dialog, patients.getSelectionModel().getSelectedItem(), saved -> {
            profileChanged.set(true);
            if (selectedPatient != null && selectedPatient.getId() == saved.getId()) {
                setPatient(saved);
            }
            runSearch.run();
        }));
        // Double-clicking a row selects that patient.
        patients.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && !select.isDisabled()) {
                select.fire();
            }
        });
        close.setOnAction(event -> dialog.close());
        // When the dialog closes, refresh the appointments if a patient profile changed.
        dialog.setOnHidden(event -> {
            if (profileChanged.get()) {
                loadAppointments(appointmentOffset, "Patient profile updated.");
            }
        });
        // Show the dialog and load the first page.
        dialog.show();
        searchField.requestFocus();
        runSearch.run();
    }

    /**
     * Loads one page of patients into the dialog's table and points the Previous and Next buttons at the
     * pages before and after it.
     */
    private void loadPatients(TableView<Patient> patients, Button previous, Button next, Label feedback,
                              String search, int offset) {
        submit(feedback, "Loading patients…", () -> store.patients(search, offset), rows -> {
            patients.getSelectionModel().clearSelection();
            patients.getItems().setAll(page(rows));
            patients.setPlaceholder(new Label(search.isBlank() ? "No patient profiles" : "No matching patients"));
            previous.setDisable(offset == 0);
            next.setDisable(rows.size() <= ClinicStore.PAGE_SIZE);
            previous.setOnAction(event -> loadPatients(patients, previous, next, feedback,
                    search, offset - ClinicStore.PAGE_SIZE));
            next.setOnAction(event -> loadPatients(patients, previous, next, feedback,
                    search, offset + ClinicStore.PAGE_SIZE));
            message(feedback, "Page " + (offset / ClinicStore.PAGE_SIZE + 1), false);
        });
    }

    /**
     * Opens the Add patient / Edit profile dialog.
     *
     * @param owner the window the dialog belongs to
     * @param patient the patient to edit, or null to add a new one
     * @param saved called with the saved patient after a successful save
     */
    private void showPatientEditor(Stage owner, Patient patient, Consumer<Patient> saved) {
        // A null patient means a new one is being added.
        boolean creating = patient == null;
        TextField firstName = new TextField(creating ? "" : patient.getFirstName());
        TextField lastName = new TextField(creating ? "" : patient.getLastName());
        TextField phone = new TextField(creating ? "" : patient.getPhone());
        TextField address = new TextField(creating ? "" : patient.getAddress());
        // Form fields, each with a label.
        VBox form = new VBox(7, fieldLabel("First name", firstName), firstName, fieldLabel("Last name", lastName),
                lastName, fieldLabel("Phone", phone), phone, fieldLabel("Address", address), address);

        // Save (Enter key) and Cancel (Esc key) buttons.
        Button save = new Button(creating ? "Add patient" : "Save changes");
        save.getStyleClass().add("primary");
        save.setDefaultButton(true);
        Button close = new Button("Cancel");
        close.setCancelButton(true);
        Label feedback = new Label();
        feedback.setWrapText(true);
        VBox contents = new VBox(14, form, new HBox(8, save, close));
        contents.disableProperty().bind(busy);
        VBox root = new VBox(10, contents, feedback);
        Stage dialog = dialog(owner, creating ? "Add patient" : "Edit profile", root, 410, 365);
        // Check the input before saving: all fields are required, and the phone must be 10 digits.
        save.setOnAction(event -> {
            String first = firstName.getText().strip();
            String last = lastName.getText().strip();
            String number = phone.getText().strip();
            String street = address.getText().strip();
            if (first.isEmpty() || last.isEmpty() || number.isEmpty() || street.isEmpty()) {
                message(feedback, "Complete all four fields.", true);
                return;
            }
            if (!number.matches("[0-9]{10}")) {
                message(feedback, "Enter a 10-digit phone number.", true);
                phone.requestFocus();
                return;
            }
            // Save in the background: create or update, depending on the mode.
            submit(feedback, "Saving patient profile…",
                    () -> creating ? store.createPatient(first, last, number, street)
                            : store.updatePatient(patient.getId(), first, last, number, street),
                    updated -> {
                        dialog.close();
                        saved.accept(updated);
                    });
        });
        close.setOnAction(event -> dialog.close());
        dialog.show();
        firstName.requestFocus();
    }

    /**
     * Called when the doctor or date changes. Clears the chosen time and reloads the available slots, unless
     * the code itself is filling in the form.
     */
    private void changeSlotContext() {
        if (!fillingForm) {
            selectedTime = null;
            message(formFeedback, "", false);
            loadSlots();
        }
    }

    /**
     * Asks the database which times the chosen doctor already has booked on the chosen date, then redraws the
     * slot grid.
     */
    private void loadSlots() {
        slotGrid.getChildren().clear();
        Doctor doctor = doctorChoice.getValue();
        LocalDate date = datePicker.getValue();
        if (doctor == null || date == null) {
            showSlots(null, List.of());
            return;
        }
        // When rescheduling, ignore the appointment's own current slot so it shows as available.
        int editingId = appointmentBeingEdited == null ? 0 : appointmentBeingEdited.getId();
        submit(slotNote, "Checking availability…", () -> store.bookedTimes(doctor.getId(), date, editingId),
                booked -> showSlots(date, booked));
    }

    /**
     * Draws the grid of time slot buttons. Booked or past times are disabled, with a tooltip explaining why.
     *
     * @param date the chosen date, or null to show a disabled placeholder grid
     * @param booked times that are already taken
     */
    private void showSlots(LocalDate date, List<LocalTime> booked) {
        slotGrid.getChildren().clear();
        ToggleGroup times = new ToggleGroup();
        LocalDateTime now = LocalDateTime.now();
        List<LocalTime> slots = date == null ? Appointment.weekdaySlots() : Appointment.slotsOn(date);
        // Number of slots the user can pick.
        int open = 0;
        for (int index = 0; index < slots.size(); index++) {
            LocalTime time = slots.get(index);
            // A slot is unavailable if it's booked or already in the past.
            boolean taken = booked.contains(time);
            boolean elapsed = date != null && !date.atTime(time).isAfter(now);
            ToggleButton slot = new ToggleButton(Appointment.formatTime(time));
            slot.getStyleClass().add("time-slot");
            slot.setMaxWidth(Double.MAX_VALUE);
            slot.setToggleGroup(times);
            slot.setDisable(date == null || taken || elapsed);
            if (taken || elapsed) {
                String reason = taken ? "Booked" : "Time has passed";
                slot.setTooltip(new Tooltip(reason));
                slot.setAccessibleText(slot.getText() + ", " + reason);
            } else if (!slot.isDisabled()) {
                // An available slot: count it, and keep it selected if it was the chosen time.
                open++;
                slot.setSelected(time.equals(selectedTime));
            }
            // Clicking a slot makes it the chosen time.
            slot.setOnAction(event -> {
                slot.setSelected(true);
                selectedTime = time;
                message(formFeedback, "", false);
            });
            // Place the slot in the 4-column grid (row = index / 4).
            slotGrid.add(slot, index % 4, index / 4);
        }
        // If the previously chosen time is no longer available, forget it.
        if (times.getSelectedToggle() == null) {
            selectedTime = null;
        }
        // Summary text above the grid.
        String summary = date == null ? "Choose a doctor and date." : switch (open) {
            case 0 -> "No times available";
            case 1 -> "1 time available";
            default -> open + " times available";
        };
        message(slotNote, summary, false);
    }

    /**
     * Loads an upcoming appointment into the booking form so it can be rescheduled.
     */
    private void beginEdit(Appointment appointment) {
        if (!appointment.isUpcoming(LocalDateTime.now())) {
            message(status, "Only upcoming appointments can be rescheduled.", true);
            return;
        }
        appointmentBeingEdited = appointment;
        editing.set(true);
        // fillingForm stops the change listeners from clearing the time while the values are set.
        fillingForm = true;
        setPatient(appointment.getPatient());
        doctors.stream().filter(doctor -> doctor.getId() == appointment.getDoctor().getId())
                .findFirst().ifPresent(doctorChoice::setValue);
        datePicker.setValue(appointment.getDate());
        selectedTime = appointment.getTime();
        fillingForm = false;
        message(formFeedback, "Editing appointment #" + appointment.getId() + ".", false);
        loadSlots();
    }

    /**
     * Checks the booking form, then books a new appointment or saves the reschedule in the background.
     */
    private void saveBooking() {
        if (selectedPatient == null) {
            message(formFeedback, "Select a patient.", true);
            return;
        }
        Doctor doctor = doctorChoice.getValue();
        LocalDate date = datePicker.getValue();
        LocalTime time = selectedTime;
        if (doctor == null || date == null || time == null) {
            message(formFeedback, "Select a doctor, date and time.", true);
            return;
        }
        Appointment original = appointmentBeingEdited;
        int patientId = selectedPatient.getId();
        // The background work returns nothing (null); only success or failure matters.
        submit(formFeedback, "Saving appointment…", () -> {
            if (original == null) {
                store.book(patientId, doctor.getId(), date, time);
            } else {
                store.reschedule(original, doctor.getId(), date, time);
            }
            return null;
        }, saved -> {
            clearBooking();
            String confirmation = original == null ? "Appointment booked." : "Appointment rescheduled.";
            loadAppointments(0, confirmation);
        });
    }

    /**
     * Shows a confirmation dialog, and cancels the appointment if the user confirms.
     */
    private void confirmCancellation(Stage owner, Appointment appointment) {
        if (!appointment.isUpcoming(LocalDateTime.now())) {
            message(status, "Only upcoming appointments can be cancelled.", true);
            return;
        }
        // Describe the appointment so the user can check it's the right one.
        Label details = new Label(patientFullName(appointment.getPatient()) + " with "
                + appointment.getDoctor().getName() + "\n" + DISPLAY_DATE.format(appointment.getDate())
                + " at " + Appointment.formatTime(appointment.getTime()));
        details.setWrapText(true);
        Button keep = new Button("Keep appointment");
        keep.setCancelButton(true);
        Button cancel = new Button("Cancel appointment");
        cancel.getStyleClass().add("danger");
        Label feedback = new Label();
        feedback.setWrapText(true);
        HBox actions = new HBox(8, keep, cancel);
        actions.disableProperty().bind(busy);
        Label effect = new Label("Cancelling will make this time available for another booking.");
        effect.setWrapText(true);
        effect.getStyleClass().add("muted");
        Stage dialog = dialog(owner, "Cancel appointment?", new VBox(12, details, effect, actions, feedback),
                440, 173);
        keep.setOnAction(event -> dialog.close());
        // On confirm: cancel in the background, close the dialog, reload the list, and refresh the slot grid
        // if it shows the same doctor and day.
        cancel.setOnAction(event -> submit(feedback, "Cancelling appointment…", () -> {
            store.cancel(appointment);
            return null;
        }, saved -> {
            dialog.close();
            loadAppointments(appointmentOffset, "Appointment cancelled.", () -> {
                Doctor doctor = doctorChoice.getValue();
                if (doctor != null && doctor.getId() == appointment.getDoctor().getId()
                        && appointment.getDate().equals(datePicker.getValue())) {
                    loadSlots();
                }
            });
        }));
        dialog.show();
        keep.requestFocus();
    }

    /**
     * Resets the booking form to an empty "New appointment" state.
     */
    private void clearBooking() {
        appointmentBeingEdited = null;
        editing.set(false);
        fillingForm = true;
        setPatient(null);
        doctorChoice.setValue(null);
        datePicker.setValue(null);
        fillingForm = false;
        selectedTime = null;
        showSlots(null, List.of());
        message(formFeedback, "", false);
    }

    /**
     * Shows a patient (or no patient) on the booking form.
     */
    private void setPatient(Patient patient) {
        selectedPatient = patient;
        patientName.setText(patient == null ? "No patient selected" : patientFullName(patient));
        patientContact.setText(patient == null ? "" : "Patient #" + patient.getId() + "  ·  " + patient.getPhone());
        patientContact.setManaged(patient != null);
        patientContact.setVisible(patient != null);
    }

    /**
     * Creates a modal dialog window that belongs to {@code owner}, uses the app stylesheet, and can't be
     * closed while the app is busy.
     */
    private Stage dialog(Stage owner, String title, Parent content, double width, double height) {
        Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle(title);
        VBox root = new VBox(content);
        VBox.setVgrow(content, Priority.ALWAYS);
        root.getStyleClass().add("dialog-pane-local");
        dialog.setScene(styledScene(root, width, height));
        dialog.setMinWidth(width);
        dialog.setMinHeight(height);
        guardCloseWhileBusy(dialog);
        return dialog;
    }

    /**
     * Stops the user from closing a window while a database task is running.
     */
    private void guardCloseWhileBusy(Stage stage) {
        stage.setOnCloseRequest(event -> {
            if (busy.get()) {
                event.consume();
            }
        });
    }

    /**
     * Runs database work on the background thread, then handles the result back on the JavaFX thread.
     *
     * Only one task runs at a time; a request made while busy is ignored.
     *
     * @param feedback label that shows the progress message and any error
     * @param progress message shown while the work runs
     * @param work the database call to run
     * @param done what to do with the result if it succeeds
     */
    private <T> void submit(Label feedback, String progress, Callable<T> work, Consumer<T> done) {
        if (busy.get()) {
            return;
        }
        busy.set(true);
        message(feedback, progress, false);
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.call();
            }
        };
        // Success: pass the result on (this runs on the JavaFX thread).
        task.setOnSucceeded(event -> {
            busy.set(false);
            done.accept(task.getValue());
        });
        // Failure: show a friendly message based on the type of error.
        task.setOnFailed(event -> {
            busy.set(false);
            Throwable error = task.getException();
            // The app's own rule errors already have user-friendly messages.
            if ((error instanceof IllegalArgumentException || error instanceof IllegalStateException)
                    && error.getMessage() != null) {
                message(feedback, error.getMessage(), true);
            } else if (error instanceof SQLException sqlError && (sqlError.getErrorCode() & 255) == 5) {
                // SQLite result code 5 (SQLITE_BUSY): another program is using the database.
                message(feedback, "Clinic data is busy. Try again.", true);
            } else {
                // Anything else: show a general message, and print the error type to the console.
                message(feedback, "Could not access clinic data. Check that clinic.db is writable.", true);
                System.err.println("Clinic data operation failed: " + error.getClass().getSimpleName());
            }
        });
        // Queue the task on the database thread.
        databaseWorker.execute(task);
    }

    /**
     * Shows text in a label, styled red if it's an error.
     */
    private static void message(Label label, String text, boolean error) {
        label.setText(text);
        label.getStyleClass().remove("error-text");
        if (error) {
            label.getStyleClass().add("error-text");
        }
    }

    /**
     * Trims a list to at most PAGE_SIZE rows (drops the extra "is there a next page?" row).
     */
    private static <T> List<T> page(List<T> rows) {
        return rows.subList(0, Math.min(rows.size(), ClinicStore.PAGE_SIZE));
    }

    /**
     * Creates a read-only table column that can't be sorted or reordered; its text comes from {@code value}.
     */
    private static <T> TableColumn<T, String> column(String title, double width, Function<T, String> value) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        column.setPrefWidth(width);
        column.setMinWidth(width * 0.78);
        column.setSortable(false);
        column.setReorderable(false);
        return column;
    }

    /**
     * Returns the patient's name as "First Last".
     */
    private static String patientFullName(Patient patient) {
        return patient.getFirstName() + " " + patient.getLastName();
    }

    /**
     * Creates a section heading label.
     */
    private static Label sectionTitle(String text) {
        Label title = new Label(text);
        title.getStyleClass().add("section-title");
        return title;
    }

    /**
     * Creates a form label linked to its field (this helps screen readers).
     */
    private static Label fieldLabel(String text, Node target) {
        Label label = new Label(text);
        label.getStyleClass().add("field-label");
        label.setLabelFor(target);
        return label;
    }

    /**
     * An empty region that grows to push the controls after it to the right.
     */
    private static Region spacer() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    /**
     * Creates a scene that uses the app's stylesheet.
     */
    private static Scene styledScene(Parent root, double width, double height) {
        Scene scene = new Scene(root, width, height);
        scene.getStylesheets().add(STYLESHEET);
        return scene;
    }

    /**
     * Program entry point. Starts the JavaFX application.
     */
    public static void main(String[] args) {
        launch(args);
    }
}
