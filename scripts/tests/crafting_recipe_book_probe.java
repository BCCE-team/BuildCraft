class CraftingRecipeBookProbe {
    static class InputConstants {
        static final int KEY_ESCAPE = 256;
    }

    static class Book {
        boolean visible, narrow;
        int screenWidth, machineLeft, clicks;
        void toggleVisibility() { visible = !visible; }
        boolean isVisible() { return visible; }
        void updatePanelPosition(int guiLeft) { machineLeft = guiLeft; }
        int updateScreenPosition(int w, int i) { throw new AssertionError("missing production layout"); }
        boolean mouseClicked(double x, double y, int button) {
            clicks++;
            return visible && x >= screenWidth / 2 - 60 && x < screenWidth / 2;
        }
        boolean keyPressed(int key, int scan, int mods) { return false; }
    }

    static class Button {
        int x, y;
        Runnable action;
        void setPosition(int x, int y) { this.x = x; this.y = y; }
        boolean click(double mouseX, double mouseY, int button) {
            if (button != 0 || mouseX < x || mouseX >= x + 20 || mouseY < y || mouseY >= y + 18) return false;
            action.run();
            return true;
        }
    }

    static class RenderCompat {
        static boolean mouseClicked(Object o, double x, double y, int b) {
            if (o instanceof Button widget) return widget.click(x, y, b);
            return ((Book)o).mouseClicked(x, y, b);
        }
        static boolean keyPressed(Book book, int k, int s, int m) { return book.keyPressed(k, s, m); }
    }

    static class Screen {
        int width, height = 337, imageWidth = 176, leftPos, nativeClicks, nativeKeys;
        boolean widthTooNarrow;
        Book recipeBook;
        final Button recipeButton = new Button();
        void initProbe(int width) {
            this.width = width;
            widthTooNarrow = width < imageWidth + 176;
            recipeBook.narrow = widthTooNarrow;
            recipeBook.visible = false;
            leftPos = recipeBook.updateScreenPosition(width, imageWidth);
            recipeButton.setPosition(leftPos + 5, height / 2 - 90);
            recipeButton.action = () -> onPress(recipeButton);
        }
        void syncRecipeBookSlotPositions() {}
        protected void onPress(Button button) { throw new AssertionError("missing production toggle"); }
        public boolean mouseClicked(double x, double y, int b) { nativeClicks++; return false; }
        public boolean keyPressed(int k, int s, int m) { nativeKeys++; return false; }
        boolean nativeMouse(double x, double y) {
            if (mouseClicked(x, y, 0)) return true;
            return recipeButton.click(x, y, 0);
        }
        boolean clickToggle() { return nativeMouse(recipeButton.x + 10, recipeButton.y + 9); }
    }

    static void expect(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
    }

    static void test(String label, Screen s) {
        s.initProbe(640);
        int start = s.leftPos;
        expect(s.clickToggle() && s.recipeBook.visible, label + ": wide opens");
        expect(s.leftPos == start + 77 && s.recipeButton.x == s.leftPos + 5, label + ": wide moves once");
        expect(s.recipeBook.machineLeft == s.leftPos, label + ": coordinated origins");
        expect(s.clickToggle() && !s.recipeBook.visible && s.leftPos == start, label + ": wide closes");
        for (int width : new int[]{320, 351}) {
            s.initProbe(width);
            start = s.leftPos;
            expect(s.clickToggle() && s.recipeBook.visible && s.leftPos == start, label + ": compact opens without shift");
            int clicks = s.recipeBook.clicks;
            expect(s.nativeMouse(width / 2 - 50, 100) && s.recipeBook.clicks > clicks, label + ": click reaches book");
            expect(s.nativeMouse(width - 1, 330) && s.recipeBook.visible, label + ": compact consumes outside click");
            expect(s.keyPressed(InputConstants.KEY_ESCAPE, 0, 0) && !s.recipeBook.visible && s.leftPos == start,
                   label + ": Escape closes just the book");
        }
        s.initProbe(352);
        expect(s.clickToggle() && s.leftPos > (352 - 176) / 2, label + ": exact wide boundary");
    }

    /* CASES */
    public static void main(String[] args) {
        /* CHECKS */
        System.out.println("24 screen/target combinations OK");
    }
}
