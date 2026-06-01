module lab.eight {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.desktop;

    opens org.example.lab8 to javafx.fxml;
    exports org.example.lab8;
}