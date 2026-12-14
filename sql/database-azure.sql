-- Connect directly to the empty hosted SQL Server database.
-- Run sqlcmd with -b -v FpolyDatabase="THE_EXACT_DATABASE_NAME".
IF DB_NAME() <> N'$(FpolyDatabase)' OR DB_NAME() IN (N'master',N'model',N'msdb',N'tempdb') OR EXISTS (
    SELECT 1 FROM sys.tables WHERE is_ms_shipped=0
)
    THROW 50000,'Initialize only the specified empty FPOLY database.',1;
GO

SET QUOTED_IDENTIFIER ON;
GO
-- [02] Create tables
IF OBJECT_ID(N'dbo.Accounts',N'U') IS NOT NULL
BEGIN
    PRINT 'Legacy schema detected. Run sql/08_Migration_Plan.sql on a restored copy.';
    SET NOEXEC ON;
END;
GO
IF OBJECT_ID(N'dbo.users', N'U') IS NULL
BEGIN
    SET XACT_ABORT ON;
    BEGIN TRAN;
    CREATE TABLE dbo.users (
        id INT IDENTITY PRIMARY KEY, login VARCHAR(64) NOT NULL UNIQUE,
        name NVARCHAR(100) NOT NULL, password_hash VARCHAR(200) NOT NULL,
        role VARCHAR(10) NOT NULL CHECK(role IN ('manager','staff','customer')),
        active BIT NOT NULL DEFAULT 1
    );
    CREATE TABLE dbo.categories (
        id INT IDENTITY PRIMARY KEY, name NVARCHAR(80) NOT NULL UNIQUE,
        description NVARCHAR(200) NOT NULL DEFAULT N'', sort_order INT NOT NULL DEFAULT 0,
        active BIT NOT NULL DEFAULT 1
    );
    CREATE TABLE dbo.drinks (
        id INT IDENTITY PRIMARY KEY, category_id INT NOT NULL REFERENCES dbo.categories(id),
        name NVARCHAR(100) NOT NULL, description NVARCHAR(240) NOT NULL DEFAULT N'',
        price DECIMAL(7,0) NOT NULL CONSTRAINT CK_Products_Price CHECK(price BETWEEN 1 AND 1000000),
        active BIT NOT NULL DEFAULT 1, image VARCHAR(80) NULL
    );
    CREATE TABLE dbo.ProductOptions (
        product_id INT NOT NULL REFERENCES dbo.drinks(id),
        kind VARCHAR(5) NOT NULL CHECK(kind IN ('sugar','ice')),
        level TINYINT NOT NULL CHECK(level IN (0,25,50,75,100)),
        PRIMARY KEY (product_id,kind,level)
    );
    CREATE TABLE dbo.CafeTables (
        id INT IDENTITY PRIMARY KEY, name NVARCHAR(40) NOT NULL UNIQUE,
        token UNIQUEIDENTIFIER NOT NULL UNIQUE DEFAULT NEWID(), active BIT NOT NULL DEFAULT 1
    );
    CREATE TABLE dbo.PickupSlots (
        id INT IDENTITY PRIMARY KEY, starts_at DATETIME2(0) NOT NULL UNIQUE,
        capacity INT NOT NULL CHECK(capacity BETWEEN 1 AND 200), active BIT NOT NULL DEFAULT 1
    );
    CREATE TABLE dbo.bills (
        id INT IDENTITY PRIMARY KEY, request_id UNIQUEIDENTIFIER NOT NULL UNIQUE,
        token UNIQUEIDENTIFIER NOT NULL UNIQUE DEFAULT NEWID(), channel VARCHAR(10) NOT NULL,
        table_id INT NULL REFERENCES dbo.CafeTables(id), table_name NVARCHAR(40) NULL,
        slot_id INT NULL REFERENCES dbo.PickupSlots(id),
        customer_id INT NULL REFERENCES dbo.users(id), staff_id INT NULL REFERENCES dbo.users(id),
        customer_name NVARCHAR(100) NULL, phone VARCHAR(15) NULL,
        status VARCHAR(12) NOT NULL DEFAULT 'pending' CHECK(status IN ('pending','accepted','preparing','ready','served','cancelled')),
        cancel_reason NVARCHAR(240) NULL, total DECIMAL(9,0) NOT NULL CONSTRAINT CK_Orders_Total CHECK(total > 0),
        created_at DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
        CHECK ((channel='table' AND table_id IS NOT NULL AND slot_id IS NULL)
            OR (channel='pickup' AND slot_id IS NOT NULL AND table_id IS NULL)
            OR (channel='counter' AND slot_id IS NULL AND staff_id IS NOT NULL))
    );
    CREATE INDEX IX_Orders_Slot ON dbo.bills(slot_id,status);
    CREATE INDEX IX_Orders_Customer ON dbo.bills(customer_id,id);
    CREATE TABLE dbo.bill_details (
        id INT IDENTITY PRIMARY KEY, order_id INT NOT NULL REFERENCES dbo.bills(id),
        product_id INT NOT NULL REFERENCES dbo.drinks(id), product_name NVARCHAR(100) NOT NULL,
        unit_price DECIMAL(7,0) NOT NULL CONSTRAINT CK_OrderItems_Price CHECK(unit_price > 0),
        quantity INT NOT NULL CHECK(quantity BETWEEN 1 AND 20),
        sugar VARCHAR(3) NOT NULL, ice VARCHAR(3) NOT NULL
    );
    CREATE INDEX IX_OrderItems_Order ON dbo.bill_details(order_id);
    CREATE TABLE dbo.Invoices (
        id INT IDENTITY PRIMARY KEY, order_id INT NOT NULL UNIQUE REFERENCES dbo.bills(id),
        staff_id INT NOT NULL REFERENCES dbo.users(id),
        total DECIMAL(9,0) NOT NULL CONSTRAINT CK_Invoices_Total CHECK(total > 0),
        method VARCHAR(10) NOT NULL CHECK(method IN ('cash','transfer')),
        paid_at DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME()
    );
    CREATE INDEX IX_Invoices_PaidAt ON dbo.Invoices(paid_at);
    CREATE TABLE dbo.Shifts (
        id INT IDENTITY PRIMARY KEY, staff_id INT NOT NULL REFERENCES dbo.users(id),
        starts_at DATETIME2(0) NOT NULL, ends_at DATETIME2(0) NOT NULL,
        CHECK(ends_at > starts_at)
    );
    CREATE TABLE dbo.Ingredients (
        id INT IDENTITY PRIMARY KEY, name NVARCHAR(100) NOT NULL UNIQUE, unit NVARCHAR(20) NOT NULL
    );
    CREATE TABLE dbo.StockMoves (
        id INT IDENTITY PRIMARY KEY, ingredient_id INT NOT NULL REFERENCES dbo.Ingredients(id),
        staff_id INT NOT NULL REFERENCES dbo.users(id), kind VARCHAR(10) NOT NULL,
        quantity DECIMAL(12,3) NOT NULL, note NVARCHAR(240) NOT NULL,
        created_at DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
        CHECK ((kind='in' AND quantity>0) OR (kind='out' AND quantity<0) OR (kind='adjust' AND quantity<>0))
    );

    COMMIT;
END;
GO
-- [03] Constraints and indexes
-- Lab 6 beverage classification
IF COL_LENGTH(N'dbo.drinks', N'is_beverage') IS NULL
BEGIN
    SET XACT_ABORT ON;
    BEGIN TRAN;
    ALTER TABLE dbo.drinks ADD is_beverage BIT NOT NULL CONSTRAINT DF_Drinks_IsBeverage DEFAULT (1) WITH VALUES;
    EXEC(N'UPDATE p SET is_beverage=0 FROM dbo.drinks p JOIN dbo.categories c ON c.id=p.category_id
        WHERE c.name=N''Bánh & tráng miệng'' OR p.image IN (''croissant-bo'',''tiramisu'',''banh-flan-caramel'');');
    COMMIT;
END;
GO
-- End Lab 6 beverage classification
IF COL_LENGTH(N'dbo.users',N'email') IS NULL
    ALTER TABLE dbo.users ADD email VARCHAR(254) COLLATE Latin1_General_100_CI_AS NULL;
GO
IF COL_LENGTH(N'dbo.users',N'phone') IS NULL
    ALTER TABLE dbo.users ADD phone VARCHAR(15) NULL CONSTRAINT CK_Users_Phone CHECK (
        phone IS NULL OR (DATALENGTH(phone) BETWEEN 9 AND 15 AND phone COLLATE Latin1_General_100_BIN2 NOT LIKE '%[^0-9]%'));
GO
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.users') AND name=N'UX_Users_Email')
    CREATE UNIQUE INDEX UX_Users_Email ON dbo.users(email) WHERE email IS NOT NULL;
GO
IF OBJECT_ID(N'dbo.ProductOptions',N'U') IS NULL OR OBJECT_ID(N'dbo.users',N'U') IS NULL
    OR OBJECT_ID(N'dbo.drinks',N'U') IS NULL OR COL_LENGTH('dbo.drinks','sugar') IS NOT NULL
    THROW 50020,'LEGACY_SCHEMA_RUN_MIGRATION_FIRST',1;
GO
IF OBJECT_ID(N'dbo.CK_Orders_ChannelDetails',N'C') IS NULL
    ALTER TABLE dbo.bills WITH CHECK ADD CONSTRAINT CK_Orders_ChannelDetails CHECK(
        ((table_id IS NULL AND table_name IS NULL) OR (table_id IS NOT NULL AND table_name IS NOT NULL))
        AND ((channel='counter' AND staff_id IS NOT NULL) OR (channel IN ('table','pickup') AND staff_id IS NULL))
        AND (channel<>'pickup' OR (customer_name IS NOT NULL AND LEN(LTRIM(customer_name))>0
            AND phone IS NOT NULL AND LEN(phone) BETWEEN 9 AND 15 AND phone NOT LIKE '%[^0-9]%')));
IF OBJECT_ID(N'dbo.CK_Orders_CancelReason',N'C') IS NULL
    ALTER TABLE dbo.bills WITH CHECK ADD CONSTRAINT CK_Orders_CancelReason CHECK(
        (status='cancelled' AND cancel_reason IS NOT NULL AND LEN(LTRIM(cancel_reason))>0)
        OR (status<>'cancelled' AND cancel_reason IS NULL));
IF OBJECT_ID(N'dbo.CK_OrderItems_Options',N'C') IS NULL
    ALTER TABLE dbo.bill_details WITH CHECK ADD CONSTRAINT CK_OrderItems_Options CHECK(
        sugar IN ('','0','25','50','75','100') AND ice IN ('','0','25','50','75','100'));
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.StockMoves') AND name=N'IX_StockMoves_Ingredient')
    CREATE INDEX IX_StockMoves_Ingredient ON dbo.StockMoves(ingredient_id,id) INCLUDE(quantity);
IF COL_LENGTH('dbo.StockMoves','request_id') IS NULL
    ALTER TABLE dbo.StockMoves ADD request_id UNIQUEIDENTIFIER NULL;
GO
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.StockMoves') AND name=N'UX_StockMoves_Request')
    CREATE UNIQUE INDEX UX_StockMoves_Request ON dbo.StockMoves(request_id) WHERE request_id IS NOT NULL;
IF OBJECT_ID(N'dbo.OrderStatusEvents',N'U') IS NULL
    CREATE TABLE dbo.OrderStatusEvents (
        id INT IDENTITY PRIMARY KEY,
        order_id INT NOT NULL REFERENCES dbo.bills(id),
        actor_id INT NULL REFERENCES dbo.users(id),
        from_status VARCHAR(12) NULL, to_status VARCHAR(12) NOT NULL,
        reason NVARCHAR(240) NULL, occurred_at DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
        CONSTRAINT UQ_OrderStatusEvents_Step UNIQUE(order_id,to_status),
        CONSTRAINT CK_OrderStatusEvents_Transition CHECK(
            (from_status IS NULL AND to_status='pending') OR
            (from_status IS NOT NULL AND actor_id IS NOT NULL AND (
                (from_status='pending' AND to_status IN ('accepted','cancelled')) OR
                (from_status='accepted' AND to_status='preparing') OR
                (from_status='preparing' AND to_status='ready') OR
                (from_status='ready' AND to_status='served')))),
        CONSTRAINT CK_OrderStatusEvents_Reason CHECK(
            (to_status='cancelled' AND reason IS NOT NULL AND LEN(LTRIM(reason))>0)
            OR (to_status<>'cancelled' AND reason IS NULL))
    );
GO
IF OBJECT_ID(N'dbo.TableSessions',N'U') IS NULL
    CREATE TABLE dbo.TableSessions (
        id INT IDENTITY PRIMARY KEY,
        table_id INT NOT NULL REFERENCES dbo.CafeTables(id),
        request_id UNIQUEIDENTIFIER NOT NULL UNIQUE,
        opened_by INT NOT NULL REFERENCES dbo.users(id),
        opened_at DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
        closed_by INT NULL REFERENCES dbo.users(id),
        closed_at DATETIME2(0) NULL,
        CONSTRAINT UQ_TableSessions_Table UNIQUE(id,table_id),
        CONSTRAINT CK_TableSessions_Closure CHECK(
            (closed_at IS NULL AND closed_by IS NULL) OR
            (closed_at IS NOT NULL AND closed_by IS NOT NULL AND closed_at>=opened_at))
    );
IF COL_LENGTH('dbo.bills','session_id') IS NULL
    ALTER TABLE dbo.bills ADD session_id INT NULL;
GO
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.TableSessions') AND name='UX_TableSessions_Open')
    CREATE UNIQUE INDEX UX_TableSessions_Open ON dbo.TableSessions(table_id) WHERE closed_at IS NULL;
IF OBJECT_ID(N'dbo.FK_Orders_TableSession',N'F') IS NULL
    ALTER TABLE dbo.bills WITH CHECK ADD CONSTRAINT FK_Orders_TableSession
        FOREIGN KEY(session_id,table_id) REFERENCES dbo.TableSessions(id,table_id);
IF OBJECT_ID(N'dbo.CK_Orders_SessionTable',N'C') IS NULL
    ALTER TABLE dbo.bills WITH CHECK ADD CONSTRAINT CK_Orders_SessionTable
        CHECK(session_id IS NULL OR (table_id IS NOT NULL AND channel IN ('table','counter')));
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.bills') AND name='IX_Orders_Session')
    CREATE INDEX IX_Orders_Session ON dbo.bills(session_id,status) INCLUDE(table_id);
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.bills') AND name='IX_Orders_LegacyTable')
    CREATE INDEX IX_Orders_LegacyTable ON dbo.bills(table_id,status) INCLUDE(session_id)
        WHERE session_id IS NULL AND table_id IS NOT NULL;
GO
IF OBJECT_ID(N'dbo.ProductPriceEvents',N'U') IS NULL
    CREATE TABLE dbo.ProductPriceEvents (
        id INT IDENTITY PRIMARY KEY,
        product_id INT NOT NULL REFERENCES dbo.drinks(id),
        actor_id INT NOT NULL REFERENCES dbo.users(id),
        old_price DECIMAL(7,0) NOT NULL,
        new_price DECIMAL(7,0) NOT NULL,
        occurred_at DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
        CONSTRAINT CK_ProductPriceEvents_Change CHECK(old_price BETWEEN 1 AND 1000000
            AND new_price BETWEEN 1 AND 1000000 AND old_price<>new_price)
    );
GO
IF OBJECT_ID(N'dbo.PaymentReceipts',N'U') IS NULL
    CREATE TABLE dbo.PaymentReceipts (
        id INT IDENTITY CONSTRAINT PK_PaymentReceipts PRIMARY KEY,
        request_id UNIQUEIDENTIFIER NULL,
        order_id INT NOT NULL CONSTRAINT FK_PaymentReceipts_Order REFERENCES dbo.bills(id),
        staff_id INT NOT NULL CONSTRAINT FK_PaymentReceipts_Staff REFERENCES dbo.users(id),
        amount DECIMAL(9,0) NOT NULL CONSTRAINT CK_PaymentReceipts_Amount CHECK(amount>0),
        method VARCHAR(10) NOT NULL CONSTRAINT CK_PaymentReceipts_Method CHECK(method IN ('cash','transfer')),
        bank_reference VARCHAR(80) COLLATE Latin1_General_100_CI_AS NULL,
        received_at DATETIME2(0) NOT NULL CONSTRAINT DF_PaymentReceipts_Time DEFAULT SYSUTCDATETIME(),
        CONSTRAINT CK_PaymentReceipts_Reference CHECK((method='transfer' AND request_id IS NOT NULL
                AND bank_reference IS NOT NULL AND LEN(LTRIM(bank_reference))>0)
            OR ((method='cash' OR request_id IS NULL) AND bank_reference IS NULL))
    );
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.PaymentReceipts') AND name=N'UX_PaymentReceipts_Request')
    CREATE UNIQUE INDEX UX_PaymentReceipts_Request ON dbo.PaymentReceipts(request_id) WHERE request_id IS NOT NULL;
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.PaymentReceipts') AND name=N'UX_PaymentReceipts_Bank')
    CREATE UNIQUE INDEX UX_PaymentReceipts_Bank ON dbo.PaymentReceipts(bank_reference) WHERE bank_reference IS NOT NULL;
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.PaymentReceipts') AND name=N'IX_PaymentReceipts_Order')
    CREATE INDEX IX_PaymentReceipts_Order ON dbo.PaymentReceipts(order_id) INCLUDE(amount,method);
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.PaymentReceipts') AND name=N'IX_PaymentReceipts_Time')
    CREATE INDEX IX_PaymentReceipts_Time ON dbo.PaymentReceipts(received_at) INCLUDE(order_id,amount,method);
IF COL_LENGTH(N'dbo.users',N'password_change_required') IS NULL
    ALTER TABLE dbo.users ADD password_change_required BIT NOT NULL CONSTRAINT DF_Users_ChangeRequired DEFAULT 0;
IF OBJECT_ID(N'dbo.CustomerPasswordRecoveries', N'U') IS NULL
BEGIN
    CREATE TABLE dbo.CustomerPasswordRecoveries (
        user_id INT NOT NULL CONSTRAINT PK_CustomerPasswordRecoveries PRIMARY KEY
            CONSTRAINT FK_CustomerPasswordRecoveries_User REFERENCES dbo.users(id) ON DELETE CASCADE,
        recipient_email VARCHAR(254) COLLATE Latin1_General_100_CI_AS NOT NULL,
        password_version BINARY(32) NOT NULL,
        code_hash CHAR(64) NOT NULL CONSTRAINT UQ_CustomerPasswordRecoveries_Code UNIQUE,
        expires_at DATETIME2(0) NOT NULL
    );
END;
IF COL_LENGTH(N'dbo.TableSessions',N'checkout_at') IS NULL
    ALTER TABLE dbo.TableSessions ADD checkout_at DATETIME2(0) NULL,
        checkout_by INT NULL CONSTRAINT FK_TableSessions_CheckoutBy REFERENCES dbo.users(id),
        checkout_order_id INT NULL CONSTRAINT FK_TableSessions_CheckoutOrder REFERENCES dbo.bills(id);
GO
IF OBJECT_ID(N'dbo.CK_TableSessions_Checkout',N'C') IS NULL
    ALTER TABLE dbo.TableSessions WITH CHECK ADD CONSTRAINT CK_TableSessions_Checkout CHECK(
        (checkout_at IS NULL AND checkout_by IS NULL AND checkout_order_id IS NULL) OR
        (checkout_at IS NOT NULL AND checkout_at>=opened_at
            AND ((checkout_by IS NOT NULL AND checkout_order_id IS NULL)
                OR (checkout_by IS NULL AND checkout_order_id IS NOT NULL))));
IF OBJECT_ID(N'dbo.CK_OrderStatusEvents_Transition',N'C') IS NOT NULL
    ALTER TABLE dbo.OrderStatusEvents DROP CONSTRAINT CK_OrderStatusEvents_Transition;
ALTER TABLE dbo.OrderStatusEvents WITH CHECK ADD CONSTRAINT CK_OrderStatusEvents_Transition CHECK(
    (from_status IS NULL AND to_status='pending') OR
    (from_status IS NOT NULL AND actor_id IS NOT NULL AND (
        (from_status='pending' AND to_status IN ('accepted','cancelled')) OR
        (from_status='accepted' AND to_status IN ('preparing','cancelled')) OR
        (from_status='preparing' AND to_status IN ('ready','cancelled')) OR
        (from_status='ready' AND to_status IN ('served','cancelled')))));
GO
IF COL_LENGTH(N'dbo.PickupSlots',N'grace_minutes') IS NULL
    ALTER TABLE dbo.PickupSlots ADD grace_minutes SMALLINT NOT NULL CONSTRAINT DF_PickupSlots_Grace DEFAULT 30,
        CONSTRAINT CK_PickupSlots_Grace CHECK(grace_minutes BETWEEN 5 AND 180);
IF COL_LENGTH(N'dbo.bills',N'pickup_code') IS NULL
    ALTER TABLE dbo.bills ADD pickup_code CHAR(12) NULL,
        arrived_at DATETIME2(0) NULL, arrived_by INT NULL CONSTRAINT FK_Bills_ArrivedBy REFERENCES dbo.users(id);
GO
UPDATE dbo.bills SET pickup_code=UPPER(RIGHT(CONVERT(VARCHAR(36),NEWID()),12)) WHERE channel='pickup' AND pickup_code IS NULL;
IF OBJECT_ID(N'dbo.CK_Bills_PickupLifecycle',N'C') IS NULL
    ALTER TABLE dbo.bills WITH CHECK ADD CONSTRAINT CK_Bills_PickupLifecycle CHECK(
        ((channel='pickup' AND pickup_code IS NOT NULL) OR (channel<>'pickup' AND pickup_code IS NULL AND arrived_at IS NULL))
        AND ((arrived_at IS NULL AND arrived_by IS NULL) OR (arrived_at IS NOT NULL AND arrived_by IS NOT NULL)));
IF NOT EXISTS(SELECT 1 FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.bills') AND name=N'IX_Bills_PickupPhone')
    CREATE INDEX IX_Bills_PickupPhone ON dbo.bills(slot_id,phone,status) WHERE slot_id IS NOT NULL;
IF OBJECT_ID(N'dbo.PickupDispositions',N'U') IS NULL
    CREATE TABLE dbo.PickupDispositions (
        order_id INT CONSTRAINT PK_PickupDispositions PRIMARY KEY CONSTRAINT FK_PickupDispositions_Order REFERENCES dbo.bills(id),
        actor_id INT NOT NULL CONSTRAINT FK_PickupDispositions_Actor REFERENCES dbo.users(id),
        kind VARCHAR(10) NOT NULL CONSTRAINT CK_PickupDispositions_Kind CHECK(kind IN ('no_show','cancelled')),
        occurred_at DATETIME2(0) NOT NULL CONSTRAINT DF_PickupDispositions_Time DEFAULT SYSUTCDATETIME()
    );
IF OBJECT_ID(N'dbo.PickupWaste',N'U') IS NULL
    CREATE TABLE dbo.PickupWaste (
        order_id INT NOT NULL CONSTRAINT FK_PickupWaste_Disposition REFERENCES dbo.PickupDispositions(order_id),
        ingredient_id INT NOT NULL CONSTRAINT FK_PickupWaste_Ingredient REFERENCES dbo.Ingredients(id),
        quantity DECIMAL(12,3) NOT NULL CONSTRAINT CK_PickupWaste_Quantity CHECK(quantity>0),
        CONSTRAINT PK_PickupWaste PRIMARY KEY(order_id,ingredient_id)
    );
IF COL_LENGTH(N'dbo.bills',N'content_revision') IS NULL
    ALTER TABLE dbo.bills ADD content_revision INT NOT NULL CONSTRAINT DF_Bills_Revision DEFAULT 0;
IF OBJECT_ID(N'dbo.BillRevisions',N'U') IS NULL
    CREATE TABLE dbo.BillRevisions (
        order_id INT NOT NULL CONSTRAINT FK_BillRevisions_Order REFERENCES dbo.bills(id),
        revision INT NOT NULL CONSTRAINT CK_BillRevisions_Revision CHECK(revision>0),
        request_id UNIQUEIDENTIFIER NOT NULL CONSTRAINT UQ_BillRevisions_Request UNIQUE,
        actor_id INT NOT NULL CONSTRAINT FK_BillRevisions_Actor REFERENCES dbo.users(id),
        previous_total DECIMAL(9,0) NOT NULL CONSTRAINT CK_BillRevisions_Total CHECK(previous_total>0),
        previous_items NVARCHAR(MAX) NOT NULL CONSTRAINT CK_BillRevisions_Previous CHECK(ISJSON(previous_items)=1),
        requested_items NVARCHAR(MAX) NOT NULL CONSTRAINT CK_BillRevisions_Requested CHECK(ISJSON(requested_items)=1),
        revised_at DATETIME2(0) NOT NULL CONSTRAINT DF_BillRevisions_Time DEFAULT SYSUTCDATETIME(),
        CONSTRAINT PK_BillRevisions PRIMARY KEY(order_id,revision)
    );
GO
-- [04] Seed local demo data
SET QUOTED_IDENTIFIER ON;
GO
SET XACT_ABORT ON;
BEGIN TRAN;

INSERT dbo.categories(name,description,sort_order)
SELECT s.name,s.description,s.sort_order FROM (VALUES
    (N'Cà phê',N'Cà phê phin và sữa',1),(N'Trà & Matcha',N'Trà trái cây và matcha',2),
    (N'Món khác',N'Đồ uống không có cà phê',3),(N'Bánh & tráng miệng',N'Bánh ngọt và món ăn kèm cà phê',4)
) s(name,description,sort_order)
WHERE NOT EXISTS(SELECT 1 FROM dbo.categories WITH(UPDLOCK,HOLDLOCK) WHERE name=s.name);

IF (SELECT COUNT(*) FROM dbo.categories WHERE name IN (N'Cà phê',N'Trà & Matcha',N'Món khác',N'Bánh & tráng miệng'))<>4
    THROW 50001, N'Không tìm thấy đủ danh mục thực đơn Cà phê FPOLY.', 1;

DECLARE @menu TABLE(seq INT IDENTITY,category NVARCHAR(80),name NVARCHAR(100),description NVARCHAR(240),
    price DECIMAL(7,0),image VARCHAR(80) PRIMARY KEY,sugar VARCHAR(40),ice VARCHAR(40));
DECLARE @added TABLE(id INT,image VARCHAR(80));
INSERT @menu VALUES
    (N'Cà phê',N'Cà phê sữa đá',N'Cà phê phin đậm vị, cân bằng với sữa đặc.',29000,'ca-phe-sua-da','0,50,100','0,50,100'),
    (N'Cà phê',N'Cà phê đen đá',N'Vị rang đậm, hậu thơm đặc trưng của cà phê phin.',25000,'ca-phe-den-da','0,50,100','0,50,100'),
    (N'Cà phê',N'Bạc xỉu',N'Sữa béo nhẹ, điểm một lớp cà phê phin.',32000,'bac-xiu','50,100','0,50,100'),
    (N'Trà & Matcha',N'Matcha latte',N'Matcha thanh nhẹ hòa cùng sữa tươi.',39000,'matcha-latte','0,50,100','0,50,100'),
    (N'Trà & Matcha',N'Trà đào cam sả',N'Trà thơm, đào ngọt, cam tươi và hương sả.',35000,'tra-dao-cam-sa','0,50,100','0,50,100'),
    (N'Món khác',N'Ca cao sữa đá',N'Ca cao đậm, sữa béo nhẹ và ngọt vừa.',35000,'ca-cao-sua-da','50,100','0,50,100'),
    (N'Cà phê',N'Espresso',N'Một shot cà phê đậm, với lớp crema mỏng và hậu vị cacao.',29000,'espresso','',''),
    (N'Cà phê',N'Americano đá',N'Espresso pha loãng với nước, vị nhẹ và hậu rang rõ.',32000,'americano-da','0,50,100','0,50,100'),
    (N'Cà phê',N'Latte nóng',N'Espresso hòa với sữa nóng và một lớp bọt sữa mịn.',42000,'latte-nong','0,50,100',''),
    (N'Cà phê',N'Cappuccino',N'Espresso, sữa nóng, bọt sữa dày và chút cacao.',42000,'cappuccino','0,50,100',''),
    (N'Cà phê',N'Caramel macchiato đá',N'Sữa lạnh, espresso và caramel thơm ngọt.',49000,'caramel-macchiato-da','50,100','0,50,100'),
    (N'Cà phê',N'Mocha đá',N'Espresso và sữa lạnh quyện cùng sô-cô-la.',46000,'mocha-da','50,100','0,50,100'),
    (N'Cà phê',N'Cà phê kem muối',N'Cà phê phin phủ kem sữa mằn mặn, uống lạnh.',39000,'ca-phe-kem-muoi','50,100','0,50,100'),
    (N'Cà phê',N'Cà phê cốt dừa',N'Cốt dừa đá xay hòa cùng cà phê và dừa rang.',49000,'ca-phe-cot-dua','50,100',''),
    (N'Trà & Matcha',N'Trà vải',N'Trà đen thanh nhẹ với vải ngọt và đá.',39000,'tra-vai','0,50,100','0,50,100'),
    (N'Trà & Matcha',N'Trà tắc',N'Trà đen pha tắc tươi, vị chua nhẹ dễ uống.',29000,'tra-tac','0,50,100','0,50,100'),
    (N'Trà & Matcha',N'Trà xanh chanh dây',N'Trà xanh mát, vị chanh dây chua thơm.',39000,'tra-xanh-chanh-day','0,50,100','0,50,100'),
    (N'Trà & Matcha',N'Trà hibiscus dâu',N'Trà atisô đỏ cùng dâu tây, chua ngọt dịu.',42000,'tra-hibiscus-dau','0,50,100','0,50,100'),
    (N'Trà & Matcha',N'Hojicha latte đá',N'Trà xanh rang thơm hòa với sữa tươi mát lạnh.',45000,'hojicha-latte-da','0,50,100','0,50,100'),
    (N'Trà & Matcha',N'Trà sữa ô long',N'Trà ô long thơm nhẹ, pha sữa và dùng với đá.',39000,'tra-sua-o-long','0,50,100','0,50,100'),
    (N'Món khác',N'Cookies & cream đá xay',N'Sữa đá xay với bánh quy cacao nghiền và kem.',49000,'cookies-cream-da-xay','',''),
    (N'Món khác',N'Sữa chua việt quất',N'Sữa chua xay cùng việt quất, chua ngọt nhẹ.',45000,'sua-chua-viet-quat','0,50,100',''),
    (N'Món khác',N'Nước cam tươi',N'Nước cam vắt, vị ngọt tự nhiên, dùng lạnh.',35000,'nuoc-cam-tuoi','','0,50,100'),
    (N'Bánh & tráng miệng',N'Croissant bơ',N'Bánh sừng bò nhiều lớp, ngoài giòn, trong mềm và thơm bơ.',32000,'croissant-bo','',''),
    (N'Bánh & tráng miệng',N'Tiramisu',N'Bánh ngâm cà phê, xen kem mascarpone và bột cacao.',55000,'tiramisu','',''),
    (N'Bánh & tráng miệng',N'Bánh flan caramel',N'Bánh flan trứng sữa mềm mịn với caramel đắng nhẹ.',25000,'banh-flan-caramel','','');
INSERT dbo.drinks(category_id,name,description,price,image,is_beverage)
OUTPUT inserted.id,inserted.image INTO @added
SELECT c.id,m.name,m.description,m.price,m.image,CASE WHEN m.category=N'Bánh & tráng miệng' THEN 0 ELSE 1 END
FROM @menu m
JOIN dbo.categories c ON c.name=m.category
WHERE NOT EXISTS (
    SELECT 1 FROM dbo.drinks p WITH (UPDLOCK,HOLDLOCK)
    WHERE p.name=m.name OR p.image=m.image
)
ORDER BY m.seq OFFSET 0 ROWS;
INSERT dbo.ProductOptions(product_id,kind,level)
SELECT a.id,k.kind,CONVERT(TINYINT,s.value) FROM @added a JOIN @menu m ON m.image=a.image
CROSS APPLY (VALUES('sugar',m.sugar),('ice',m.ice)) k(kind,levels)
CROSS APPLY STRING_SPLIT(k.levels,',') s
WHERE k.levels<>'';
IF NOT EXISTS(SELECT 1 FROM dbo.CafeTables WITH(UPDLOCK,HOLDLOCK))
    INSERT dbo.CafeTables(name) VALUES(N'Bàn 01'),(N'Bàn 02'),(N'Bàn 03'),(N'Bàn 04');
IF NOT EXISTS(SELECT 1 FROM dbo.Ingredients WITH(UPDLOCK,HOLDLOCK))
    INSERT dbo.Ingredients(name,unit) VALUES(N'Cà phê hạt',N'kg'),(N'Sữa tươi',N'lít');
IF NOT EXISTS(SELECT 1 FROM dbo.PickupSlots WITH(UPDLOCK,HOLDLOCK))
BEGIN
    DECLARE @next DATETIME2(0)=DATEADD(HOUR,DATEDIFF(HOUR,0,SYSUTCDATETIME())+1,0);
    INSERT dbo.PickupSlots(starts_at,capacity)
    SELECT DATEADD(MINUTE,v.offset_min,@next),8 FROM (VALUES(0),(30),(60),(90),(120),(1440),(1470)) v(offset_min);
END;
COMMIT;
GO
-- [05] Procedures and views
CREATE OR ALTER PROCEDURE dbo.PlaceOrder
    @request_id UNIQUEIDENTIFIER, @channel VARCHAR(10), @table_token UNIQUEIDENTIFIER,
    @counter_table INT, @slot INT, @customer INT, @staff INT,
    @name NVARCHAR(MAX), @phone NVARCHAR(MAX), @items NVARCHAR(MAX), @expected_total INT = NULL,
    @check_item_prices BIT = 0, @edit_id INT=NULL, @expected_revision INT=NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        DECLARE @id INT, @table INT, @session INT, @capacity INT, @table_name NVARCHAR(40), @actual_token UNIQUEIDENTIFIER, @total DECIMAL(9,0),
            @revision INT,@previous_total DECIMAL(9,0),@previous_items NVARCHAR(MAX),@creator INT,@previous_status VARCHAR(12);
        IF @request_id IS NULL OR ISJSON(@items)<>1 OR @items IS NULL OR LEFT(LTRIM(@items),1)<>'['
            THROW 50003,'INVALID_ORDER_INPUT',1;
        -- Validate the original input before conversion to the narrower bill columns.
        IF @channel='pickup' AND (@name IS NULL OR DATALENGTH(@name)>200
            OR NULLIF(LTRIM(RTRIM(REPLACE(REPLACE(REPLACE(@name,NCHAR(9),' '),NCHAR(13),' '),NCHAR(10),' '))),N'') IS NULL
            OR @phone IS NULL OR DATALENGTH(@phone) NOT BETWEEN 18 AND 30
            OR DATALENGTH(@phone)<>2*LEN(@phone) OR @phone COLLATE Latin1_General_100_BIN2 LIKE N'%[^0-9]%')
            THROW 50018,'INVALID_PICKUP_CONTACT',1;
        IF @channel='pickup' AND LEN(@phone)=11 AND LEFT(@phone,2)='84' SET @phone='0'+SUBSTRING(@phone,3,9);
        DECLARE @requested TABLE(id INT,quantity INT,sugar NVARCHAR(MAX),ice NVARCHAR(MAX),expected_price INT);
        INSERT @requested
        SELECT id,quantity,sugar,ice,expected_price FROM OPENJSON(@items)
        WITH(id INT,quantity INT,sugar NVARCHAR(MAX),ice NVARCHAR(MAX),expected_price INT '$.expectedPrice');
        DECLARE @line_count INT = (SELECT COUNT(*) FROM @requested);
        IF @line_count NOT BETWEEN 1 AND 30
            THROW 50003,'INVALID_ORDER_LINES',1;
        IF EXISTS(SELECT 1 FROM @requested WHERE sugar IS NULL OR ice IS NULL OR DATALENGTH(sugar)>6 OR DATALENGTH(ice)>6
            OR sugar COLLATE Latin1_General_100_BIN2 NOT IN ('','0','25','50','75','100')
            OR ice COLLATE Latin1_General_100_BIN2 NOT IN ('','0','25','50','75','100'))
            THROW 50003,'INVALID_OPTION_VALUE',1;
        IF @customer IS NOT NULL AND NOT EXISTS(
            SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@customer AND role='customer' AND active=1)
            THROW 50007,'INVALID_ORDER_CUSTOMER',1;
        IF @channel='counter' AND NOT EXISTS(
            SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@staff AND role IN ('staff','manager') AND active=1)
            THROW 50007,'INVALID_COUNTER_OPERATOR',1;
        -- Verify the draft revision before replacing its lines.
        IF @edit_id IS NOT NULL
        BEGIN
            IF @channel<>'counter' OR @expected_revision IS NULL OR @expected_revision<0
                THROW 50009,'EDIT_BILL_INPUT',1;
            SELECT @counter_table=table_id FROM dbo.bills WHERE id=@edit_id AND channel='counter';
        END;
        -- Table lock precedes order locks in placing, closing and QR rotation.
        IF @channel='table' OR (@channel='counter' AND @counter_table IS NOT NULL)
        BEGIN
            IF @channel='table' SELECT @table=id FROM dbo.CafeTables WHERE token=@table_token;
            ELSE SET @table=@counter_table;
            SELECT @actual_token=token,@table_name=name FROM dbo.CafeTables WITH(UPDLOCK,HOLDLOCK)
            WHERE id=@table AND active=1;
            IF @actual_token IS NULL OR (@channel='table' AND @actual_token<>@table_token)
                THROW 50001,'QR_INVALID',1;
            SELECT @session=id FROM dbo.TableSessions WHERE table_id=@table AND closed_at IS NULL;
            IF @session IS NULL THROW 50014,'TABLE_SESSION_NOT_OPEN',1;
        END;
        IF @edit_id IS NOT NULL
        BEGIN
            SELECT @revision=content_revision,@previous_total=total,@creator=staff_id,@previous_status=status
            FROM dbo.bills WITH(UPDLOCK,HOLDLOCK)
            WHERE id=@edit_id AND channel='counter' AND ISNULL(session_id,0)=ISNULL(@session,0);
            IF @creator IS NULL THROW 50008,'SALE_NOT_FOUND',1;
            IF @creator<>@staff AND NOT EXISTS(SELECT 1 FROM dbo.users WHERE id=@staff AND role='manager')
                THROW 50007,'SALE_EDIT_OPERATOR',1;
            IF EXISTS(SELECT 1 FROM dbo.BillRevisions WITH(UPDLOCK,HOLDLOCK) WHERE request_id=@request_id)
            BEGIN
                IF NOT EXISTS(SELECT 1 FROM dbo.BillRevisions WHERE request_id=@request_id AND order_id=@edit_id
                    AND revision=@expected_revision+1 AND actor_id=@staff
                    AND requested_items COLLATE Latin1_General_100_BIN2=@items AND @revision=revision AND @expected_total=@previous_total)
                    THROW 50006,'SALE_EDIT_REQUEST_CONFLICT',1;
                COMMIT;
                SELECT id,token,total,content_revision FROM dbo.bills WHERE id=@edit_id FOR JSON PATH,WITHOUT_ARRAY_WRAPPER;
                RETURN;
            END;
            IF @previous_status<>'pending' OR @revision<>@expected_revision
                OR EXISTS(SELECT 1 FROM dbo.Invoices WHERE order_id=@edit_id)
                THROW 50009,'SALE_NOT_EDITABLE',1;
        END;
        IF @channel='pickup'
            SELECT @capacity=CASE WHEN active=1 AND starts_at>SYSUTCDATETIME() THEN capacity END
            FROM dbo.PickupSlots WITH(UPDLOCK,HOLDLOCK) WHERE id=@slot;
        SELECT @id=id,@total=total FROM dbo.bills WITH(UPDLOCK,HOLDLOCK) WHERE request_id=@request_id;
        IF @id IS NULL OR @edit_id IS NOT NULL
        BEGIN
            IF @channel='pickup'
            BEGIN
                IF @capacity IS NULL OR (SELECT COUNT(*) FROM dbo.bills o WHERE slot_id=@slot
                    AND (status<>'cancelled' OR EXISTS(SELECT 1 FROM dbo.PickupDispositions d WHERE d.order_id=o.id)))>=@capacity
                    THROW 50002,'SLOT_UNAVAILABLE',1;
                IF (SELECT COUNT(*) FROM dbo.bills WHERE slot_id=@slot AND phone=@phone
                        AND status IN ('pending','accepted','preparing','ready'))>=2
                    THROW 50021,'PICKUP_PHONE_LIMIT',1;
                IF (SELECT SUM(CONVERT(bigint,quantity)) FROM @requested)>20
                    THROW 50003,'PICKUP_PORTION_LIMIT',1;
            END
            ELSE IF @channel IS NULL OR @channel NOT IN ('table','counter') THROW 50003,'ITEM_UNAVAILABLE',1;

            DECLARE @lines TABLE(id INT,name NVARCHAR(100),price DECIMAL(7,0),quantity INT,sugar VARCHAR(3),ice VARCHAR(3),expected_price INT);
            INSERT @lines
            SELECT p.id,p.name,p.price,x.quantity,x.sugar,x.ice,x.expected_price
            FROM @requested x
            JOIN dbo.drinks p WITH(HOLDLOCK) ON p.id=x.id AND p.active=1
            JOIN dbo.categories c WITH(HOLDLOCK) ON c.id=p.category_id AND c.active=1
            WHERE x.quantity BETWEEN 1 AND 20
              AND NOT EXISTS (
                  SELECT 1 FROM (VALUES('sugar',x.sugar),('ice',x.ice)) k(kind,choice)
                  WHERE (k.choice='' AND EXISTS(
                         SELECT 1 FROM dbo.ProductOptions o WHERE o.product_id=p.id AND o.kind=k.kind))
                     OR (k.choice<>'' AND NOT EXISTS(
                         SELECT 1 FROM dbo.ProductOptions o WHERE o.product_id=p.id AND o.kind=k.kind
                             AND CONVERT(VARCHAR(3),o.level)=k.choice))
              );
            IF (SELECT COUNT(*) FROM @lines) <> @line_count
                THROW 50003,'ITEM_UNAVAILABLE',1;
            SELECT @total=SUM(price*quantity) FROM @lines;
            IF (@expected_total IS NOT NULL AND @total<>@expected_total)
                OR (@check_item_prices=1 AND EXISTS(SELECT 1 FROM @lines WHERE expected_price IS NULL OR price<>expected_price))
                THROW 50005,'PRICE_CHANGED',1;
            IF @edit_id IS NULL
            BEGIN
                INSERT dbo.bills(request_id,channel,table_id,table_name,session_id,slot_id,customer_id,staff_id,customer_name,phone,total,pickup_code)
                VALUES(@request_id,@channel,@table,@table_name,@session,CASE WHEN @channel='pickup' THEN @slot END,
                       @customer,@staff,@name,@phone,@total,
                       CASE WHEN @channel='pickup' THEN UPPER(RIGHT(CONVERT(VARCHAR(36),NEWID()),12)) END);
                SET @id=CONVERT(INT,SCOPE_IDENTITY());
                INSERT dbo.OrderStatusEvents(order_id,actor_id,to_status) VALUES(@id,COALESCE(@staff,@customer),'pending');
            END
            ELSE
            BEGIN
                IF @id IS NOT NULL THROW 50006,'SALE_EDIT_KEY_USED_FOR_CREATION',1;
                SET @id=@edit_id;
                SET @previous_items=(SELECT id,product_id,product_name,unit_price,quantity,sugar,ice
                    FROM dbo.bill_details WHERE order_id=@id ORDER BY id FOR JSON PATH);
                INSERT dbo.BillRevisions(order_id,revision,request_id,actor_id,previous_total,previous_items,requested_items)
                    VALUES(@id,@revision+1,@request_id,@staff,@previous_total,@previous_items,@items);
                UPDATE dbo.bills SET total=@total,content_revision=@revision+1 WHERE id=@id;
                DELETE dbo.bill_details WHERE order_id=@id;
            END;
            IF @session IS NOT NULL UPDATE dbo.TableSessions SET checkout_at=NULL,checkout_by=NULL,checkout_order_id=NULL
                WHERE id=@session AND checkout_at IS NOT NULL;
            INSERT dbo.bill_details(order_id,product_id,product_name,unit_price,quantity,sugar,ice)
            SELECT @id,id,name,price,quantity,sugar,ice FROM @lines;
        END;
        ELSE
        BEGIN
            IF NOT EXISTS (
                SELECT 1 FROM dbo.bills o LEFT JOIN dbo.CafeTables t ON t.id=o.table_id
                WHERE o.id=@id AND o.channel=@channel
                  AND ISNULL(o.customer_id,0)=ISNULL(@customer,0) AND ISNULL(o.staff_id,0)=ISNULL(@staff,0)
                  AND ISNULL(o.session_id,0)=ISNULL(@session,0)
                  AND (@channel<>'table' OR t.token=@table_token)
                  AND (@channel<>'counter' OR ISNULL(o.table_id,0)=ISNULL(@counter_table,0))
                  AND (@channel<>'pickup' OR (o.slot_id=@slot AND o.customer_name=@name AND o.phone=@phone))
            ) OR (@expected_total IS NOT NULL AND @total<>@expected_total)
                OR @line_count<>(SELECT COUNT(*) FROM dbo.bill_details WHERE order_id=@id)
                OR EXISTS (
                    SELECT id,quantity,sugar,ice,CASE WHEN @check_item_prices=1 THEN expected_price END,COUNT(*)
                    FROM @requested GROUP BY id,quantity,sugar,ice,CASE WHEN @check_item_prices=1 THEN expected_price END
                    EXCEPT
                    SELECT product_id,quantity,sugar,ice,CASE WHEN @check_item_prices=1 THEN unit_price END,COUNT(*)
                    FROM dbo.bill_details WHERE order_id=@id
                    GROUP BY product_id,quantity,sugar,ice,CASE WHEN @check_item_prices=1 THEN unit_price END
                )
                THROW 50006,'ORDER_REQUEST_CONFLICT',1;
        END;
        COMMIT;
        SELECT id,token,total,pickup_code,content_revision FROM dbo.bills WHERE id=@id FOR JSON PATH,WITHOUT_ARRAY_WRAPPER;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
CREATE OR ALTER VIEW dbo.ReceivedPayments
AS
    SELECT order_id,staff_id,amount,method,received_at FROM dbo.PaymentReceipts
    UNION ALL
    SELECT i.order_id,i.staff_id,i.total,i.method,i.paid_at FROM dbo.Invoices i
    WHERE NOT EXISTS (SELECT 1 FROM dbo.PaymentReceipts p WHERE p.order_id=i.order_id);
GO
CREATE OR ALTER PROCEDURE dbo.RequestCheckout
    @session INT=NULL,@staff INT=NULL,@order_token UNIQUEIDENTIFIER=NULL,@customer INT=NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        DECLARE @table INT,@locked_table INT,@order INT;
        IF @order_token IS NULL
        BEGIN
            IF NOT EXISTS(SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@staff AND role IN ('staff','manager') AND active=1)
                THROW 50007,'INVALID_CHECKOUT_OPERATOR',1;
        END
        ELSE
        BEGIN
            SET @staff=NULL;
            SET @session=NULL;
            SELECT @order=id,@session=session_id FROM dbo.bills WHERE token=@order_token
                AND channel='table' AND (customer_id IS NULL OR customer_id=@customer);
        END;
        SELECT @table=table_id FROM dbo.TableSessions WHERE id=@session;
        SELECT @locked_table=id FROM dbo.CafeTables WITH(UPDLOCK,HOLDLOCK) WHERE id=@table;
        IF @locked_table IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.TableSessions WHERE id=@session AND closed_at IS NULL)
            THROW 50014,'TABLE_SESSION_NOT_OPEN',1;
        IF @order IS NOT NULL AND NOT EXISTS(SELECT 1 FROM dbo.bills WHERE id=@order AND status='served')
            THROW 50019,'ORDER_NOT_SERVED',1;
        IF EXISTS(SELECT 1 FROM dbo.bills WHERE session_id=@session AND status NOT IN ('served','cancelled'))
            THROW 50019,'SESSION_HAS_PENDING_ORDERS',1;
        UPDATE dbo.TableSessions SET checkout_at=SYSUTCDATETIME(),checkout_by=@staff,checkout_order_id=@order
            WHERE id=@session AND checkout_at IS NULL;
        COMMIT;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
CREATE OR ALTER PROCEDURE dbo.ConfirmPayment
    @id INT,@staff INT,@method VARCHAR(10),@amount INT,@request UNIQUEIDENTIFIER=NULL,
    @bank_reference VARCHAR(80)=NULL,@return_result BIT=0
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        IF NOT EXISTS(SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@staff AND role IN ('staff','manager') AND active=1)
            THROW 50007,'INVALID_PAYMENT_OPERATOR',1;
        IF @amount IS NULL OR @amount<=0 OR @method IS NULL OR @method NOT IN ('cash','transfer')
            OR (@method='transfer' AND (@request IS NULL OR NULLIF(LTRIM(RTRIM(@bank_reference)),'') IS NULL))
            OR ((@method='cash' OR @request IS NULL) AND @bank_reference IS NOT NULL)
            THROW 50004,'INVALID_PAYMENT_INPUT',1;
        DECLARE @total DECIMAL(9,0),@paid BIGINT,@session INT,@table INT,@locked_table INT,
            @status VARCHAR(12),@receipt INT;
        SELECT @table=table_id FROM dbo.bills WHERE id=@id;
        IF @table IS NOT NULL SELECT @locked_table=id FROM dbo.CafeTables WITH(UPDLOCK,HOLDLOCK) WHERE id=@table;
        SELECT @total=total,@session=session_id,@status=status
            FROM dbo.bills WITH(UPDLOCK,HOLDLOCK) WHERE id=@id;
        IF @request IS NOT NULL
        BEGIN
            SELECT @receipt=id FROM dbo.PaymentReceipts WITH(UPDLOCK,HOLDLOCK) WHERE request_id=@request;
            IF @receipt IS NOT NULL AND NOT EXISTS(SELECT 1 FROM dbo.PaymentReceipts WHERE id=@receipt
                AND order_id=@id AND staff_id=@staff AND amount=@amount AND method=@method
                AND ISNULL(bank_reference,'')=ISNULL(@bank_reference,''))
                THROW 50006,'PAYMENT_REQUEST_CONFLICT',1;
        END;
        SELECT @paid=COALESCE(SUM(CONVERT(bigint,amount)),0) FROM dbo.ReceivedPayments WHERE order_id=@id;
        IF @receipt IS NULL
        BEGIN
            IF @total IS NULL OR @status<>'served'
                OR EXISTS(SELECT 1 FROM dbo.Invoices WHERE order_id=@id)
                OR @amount>@total-@paid OR (@request IS NULL AND @amount<>@total-@paid)
                OR EXISTS(SELECT 1 FROM dbo.PaymentReceipts WHERE order_id=@id AND method<>@method)
                THROW 50004,'PAYMENT_CONFLICT',1;
            IF @session IS NOT NULL AND NOT EXISTS(SELECT 1 FROM dbo.TableSessions
                WHERE id=@session AND closed_at IS NULL AND checkout_at IS NOT NULL)
                THROW 50019,'CHECKOUT_NOT_REQUESTED',1;
            INSERT dbo.PaymentReceipts(order_id,staff_id,amount,method,request_id,bank_reference)
                VALUES(@id,@staff,@amount,@method,@request,@bank_reference);
            SET @receipt=CONVERT(INT,SCOPE_IDENTITY());
            SET @paid=@paid+@amount;
            IF @paid=@total
                INSERT dbo.Invoices(order_id,staff_id,total,method) VALUES(@id,@staff,@total,@method);
        END;
        COMMIT;
        IF @return_result=1
            SELECT @receipt AS receiptId,@total-@paid AS remaining FOR JSON PATH,WITHOUT_ARRAY_WRAPPER;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
CREATE OR ALTER VIEW dbo.CatalogProducts
AS
    WITH levels AS (
        SELECT product_id,kind,STUFF(CONCAT(
            MAX(CASE level WHEN 0 THEN ',0' END), MAX(CASE level WHEN 25 THEN ',25' END),
            MAX(CASE level WHEN 50 THEN ',50' END), MAX(CASE level WHEN 75 THEN ',75' END),
            MAX(CASE level WHEN 100 THEN ',100' END)),1,1,'') AS options
        FROM dbo.ProductOptions GROUP BY product_id,kind
    )
    SELECT p.id,p.category_id,p.name,p.description,p.price,p.active,p.image,p.is_beverage,
        COALESCE(s.options,'') AS sugar,COALESCE(i.options,'') AS ice
    FROM dbo.drinks p
    LEFT JOIN levels s ON s.product_id=p.id AND s.kind='sugar'
    LEFT JOIN levels i ON i.product_id=p.id AND i.kind='ice';
GO
CREATE OR ALTER PROCEDURE dbo.SaveProduct
    @id INT,@name NVARCHAR(100),@category INT,@description NVARCHAR(240),@price DECIMAL(7,0),
    @image VARCHAR(80),@sugar VARCHAR(40),@ice VARCHAR(40),@active BIT,@operator INT,
    @is_beverage BIT=NULL,@archive BIT=0
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        IF NOT EXISTS(SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@operator AND role='manager' AND active=1)
            THROW 50007,'PRODUCT_MANAGER_REQUIRED',1;
        IF @archive=1
        BEGIN
            UPDATE dbo.drinks SET active=0 WHERE id=@id;
            IF @@ROWCOUNT=0 THROW 50008,'PRODUCT_NOT_FOUND',1;
            COMMIT;
            RETURN;
        END;
        IF @id=0
        BEGIN
            DECLARE @default_type BIT=CASE WHEN EXISTS(SELECT 1 FROM dbo.categories
                WHERE id=@category AND name=N'Bánh & tráng miệng') THEN 0 ELSE 1 END;
            INSERT dbo.drinks(name,category_id,description,price,image,active,is_beverage)
            VALUES(@name,@category,@description,@price,@image,@active,COALESCE(@is_beverage,@default_type));
            SET @id=CONVERT(INT,SCOPE_IDENTITY());
        END
        ELSE
        BEGIN
            DECLARE @previous_price DECIMAL(7,0);
            SELECT @previous_price=price FROM dbo.drinks WITH(UPDLOCK,HOLDLOCK) WHERE id=@id;
            UPDATE dbo.drinks SET name=@name,category_id=@category,description=@description,
                price=@price,image=@image,active=@active,is_beverage=COALESCE(@is_beverage,is_beverage) WHERE id=@id;
            IF @@ROWCOUNT=0 THROW 50008,'PRODUCT_NOT_FOUND',1;
            IF @previous_price<>@price
                INSERT dbo.ProductPriceEvents(product_id,actor_id,old_price,new_price)
                VALUES(@id,@operator,@previous_price,@price);
            DELETE dbo.ProductOptions WHERE product_id=@id;
        END;
        INSERT dbo.ProductOptions(product_id,kind,level)
        SELECT DISTINCT @id,k.kind,CASE WHEN s.value IN ('0','25','50','75','100') THEN CONVERT(TINYINT,s.value) END
        FROM (VALUES('sugar',@sugar),('ice',@ice)) k(kind,levels)
        CROSS APPLY STRING_SPLIT(k.levels,',') s
        WHERE k.levels<>'';
        COMMIT;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
CREATE OR ALTER PROCEDURE dbo.TransitionOrder @id INT,@operator INT,@next VARCHAR(12),@reason NVARCHAR(240)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        IF NOT EXISTS(SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@operator AND role IN ('staff','manager') AND active=1)
            THROW 50007,'INVALID_STATUS_OPERATOR',1;
        DECLARE @previous VARCHAR(12);
        SELECT @previous=status FROM dbo.bills WITH(UPDLOCK,HOLDLOCK) WHERE id=@id;
        IF @next='cancelled' AND @previous='accepted' AND NOT EXISTS(
            SELECT 1 FROM dbo.users WHERE id=@operator AND role='manager')
            THROW 50007,'ORDER_CANCELLATION_MANAGER_REQUIRED',1;
        IF @previous IS NULL OR @next IS NULL OR NOT (
            (@previous='pending' AND @next IN ('accepted','cancelled')) OR
            (@previous='accepted' AND @next IN ('preparing','cancelled')) OR
            (@previous='preparing' AND @next='ready') OR (@previous='ready' AND @next='served'))
            OR (@next='cancelled' AND (EXISTS(SELECT 1 FROM dbo.ReceivedPayments WHERE order_id=@id)
                OR NULLIF(LTRIM(RTRIM(@reason)),N'') IS NULL))
            THROW 50009,'ORDER_STATUS_CONFLICT',1;
        IF @next='served' AND EXISTS(SELECT 1 FROM dbo.bills WHERE id=@id AND channel='pickup' AND arrived_at IS NULL)
            THROW 50022,'PICKUP_ARRIVAL_REQUIRED',1;
        UPDATE dbo.bills SET status=@next,cancel_reason=CASE WHEN @next='cancelled' THEN @reason END
        WHERE id=@id;
        INSERT dbo.OrderStatusEvents(order_id,actor_id,from_status,to_status,reason)
        VALUES(@id,@operator,@previous,@next,CASE WHEN @next='cancelled' THEN @reason END);
        COMMIT;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
CREATE OR ALTER PROCEDURE dbo.ArrivePickup @id INT,@operator INT,@code CHAR(12)
AS
BEGIN
    SET NOCOUNT ON;
    IF NOT EXISTS(SELECT 1 FROM dbo.users WHERE id=@operator AND role IN ('staff','manager') AND active=1)
        THROW 50007,'INVALID_PICKUP_OPERATOR',1;
    UPDATE dbo.bills WITH(UPDLOCK) SET arrived_at=COALESCE(arrived_at,SYSUTCDATETIME()),arrived_by=COALESCE(arrived_by,@operator)
    WHERE id=@id AND channel='pickup' AND status IN ('pending','accepted','preparing','ready','served')
        AND pickup_code COLLATE Latin1_General_100_BIN2=@code;
    IF @@ROWCOUNT=0 THROW 50022,'PICKUP_CODE_OR_STATE',1;
END;
GO
CREATE OR ALTER PROCEDURE dbo.ResolvePickup
    @id INT,@operator INT,@kind VARCHAR(10),@reason NVARCHAR(240),@waste NVARCHAR(MAX)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        IF NOT EXISTS(SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@operator AND role='manager' AND active=1)
            THROW 50007,'PICKUP_MANAGER_REQUIRED',1;
        DECLARE @previous VARCHAR(12),@slot INT,@arrived DATETIME2(0),@deadline DATETIME2(0);
        SELECT @slot=slot_id FROM dbo.bills WHERE id=@id AND channel='pickup';
        SELECT @deadline=DATEADD(MINUTE,grace_minutes,starts_at) FROM dbo.PickupSlots WITH(UPDLOCK,HOLDLOCK) WHERE id=@slot;
        SELECT @previous=status,@arrived=arrived_at FROM dbo.bills WITH(UPDLOCK,HOLDLOCK) WHERE id=@id AND channel='pickup';
        IF @previous NOT IN ('pending','accepted','preparing','ready') OR @deadline IS NULL
            OR @kind IS NULL OR @kind NOT IN ('cancelled','no_show') OR NULLIF(LTRIM(RTRIM(@reason)),N'') IS NULL
            OR (@kind='no_show' AND (@arrived IS NOT NULL OR SYSUTCDATETIME()<@deadline))
            OR EXISTS(SELECT 1 FROM dbo.ReceivedPayments WHERE order_id=@id) OR ISJSON(@waste)<>1
            THROW 50022,'PICKUP_RESOLUTION_CONFLICT',1;
        DECLARE @loss TABLE(ingredient_id INT PRIMARY KEY,quantity DECIMAL(12,3) NOT NULL CHECK(quantity>0));
        INSERT @loss SELECT ingredientId,quantity FROM OPENJSON(@waste) WITH(ingredientId INT,quantity DECIMAL(12,3));
        IF (@previous IN ('preparing','ready') AND NOT EXISTS(SELECT 1 FROM @loss))
            OR (@previous IN ('pending','accepted') AND EXISTS(SELECT 1 FROM @loss))
            THROW 50022,'PICKUP_WASTE_REQUIRED_ONLY_AFTER_BREW',1;
        UPDATE dbo.bills SET status='cancelled',cancel_reason=@reason WHERE id=@id;
        INSERT dbo.OrderStatusEvents(order_id,actor_id,from_status,to_status,reason)
            VALUES(@id,@operator,@previous,'cancelled',@reason);
        IF @previous IN ('preparing','ready') OR @kind='no_show'
        BEGIN
            INSERT dbo.PickupDispositions(order_id,actor_id,kind) VALUES(@id,@operator,@kind);
            INSERT dbo.PickupWaste(order_id,ingredient_id,quantity) SELECT @id,ingredient_id,quantity FROM @loss;
        END;
        COMMIT;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
CREATE OR ALTER PROCEDURE dbo.UpdatePickupSlot @id INT,@capacity INT,@active BIT,@grace_minutes SMALLINT=NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        DECLARE @found INT;
        SELECT @found=id FROM dbo.PickupSlots WITH(UPDLOCK,HOLDLOCK) WHERE id=@id;
        IF @found IS NULL OR @capacity<(SELECT COUNT_BIG(*) FROM dbo.bills o WHERE slot_id=@id AND (status<>'cancelled' OR EXISTS(SELECT 1 FROM dbo.PickupDispositions d WHERE d.order_id=o.id)))
            THROW 50010,'SLOT_CAPACITY_CONFLICT',1;
        UPDATE dbo.PickupSlots SET capacity=@capacity,active=@active,grace_minutes=COALESCE(@grace_minutes,grace_minutes) WHERE id=@id;
        COMMIT;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
CREATE OR ALTER PROCEDURE dbo.RecordStockMove
    @ingredient INT,@operator INT,@kind VARCHAR(10),@quantity DECIMAL(12,3),@note NVARCHAR(240),@request_id UNIQUEIDENTIFIER
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        IF NOT EXISTS(SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@operator AND role='manager' AND active=1)
            THROW 50007,'INVALID_STOCK_OPERATOR',1;
        IF @request_id IS NULL THROW 50013,'STOCK_REQUEST_ID_REQUIRED',1;
        DECLARE @found INT,@balance DECIMAL(28,3),@existing INT;
        SELECT @existing=id FROM dbo.StockMoves WITH(UPDLOCK,HOLDLOCK) WHERE request_id=@request_id;
        IF @existing IS NOT NULL
        BEGIN
            IF NOT EXISTS(SELECT 1 FROM dbo.StockMoves WHERE id=@existing AND ingredient_id=@ingredient
                AND staff_id=@operator AND kind=@kind AND quantity=@quantity
                AND note COLLATE Latin1_General_100_BIN2=@note COLLATE Latin1_General_100_BIN2
                AND DATALENGTH(note)=DATALENGTH(@note))
                THROW 50013,'STOCK_REQUEST_CONFLICT',1;
            COMMIT;
            RETURN;
        END;
        SELECT @found=id FROM dbo.Ingredients WITH(UPDLOCK,HOLDLOCK) WHERE id=@ingredient;
        IF @found IS NULL THROW 50008,'INGREDIENT_NOT_FOUND',1;
        SELECT @balance=COALESCE(SUM(quantity),0) FROM dbo.StockMoves WHERE ingredient_id=@ingredient;
        IF @quantity<0 AND @balance+@quantity<0 THROW 50011,'INSUFFICIENT_STOCK',1;
        INSERT dbo.StockMoves(ingredient_id,staff_id,kind,quantity,note,request_id)
        VALUES(@ingredient,@operator,@kind,@quantity,@note,@request_id);
        COMMIT;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
CREATE OR ALTER PROCEDURE dbo.ManageTableSession
    @table INT,@manager INT,@action VARCHAR(10),@session INT=NULL,@request UNIQUEIDENTIFIER=NULL
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        IF NOT EXISTS(SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@manager AND role='manager' AND active=1)
            THROW 50007,'SESSION_MANAGER_REQUIRED',1;
        DECLARE @active BIT,@current INT,@previous INT;
        SELECT @active=active FROM dbo.CafeTables WITH(UPDLOCK,HOLDLOCK) WHERE id=@table;
        IF @active IS NULL THROW 50008,'TABLE_NOT_FOUND',1;
        SELECT @current=id FROM dbo.TableSessions WHERE table_id=@table AND closed_at IS NULL;
        IF @action='open'
        BEGIN
            IF @request IS NULL OR @active=0 THROW 50014,'TABLE_NOT_AVAILABLE',1;
            SELECT @previous=id FROM dbo.TableSessions WITH(UPDLOCK,HOLDLOCK) WHERE request_id=@request;
            IF @previous IS NOT NULL
            BEGIN
                IF NOT EXISTS(SELECT 1 FROM dbo.TableSessions WHERE id=@previous AND id=@current AND table_id=@table AND opened_by=@manager)
                    THROW 50015,'SESSION_REQUEST_CONFLICT',1;
            END
            ELSE
            BEGIN
                IF @current IS NOT NULL THROW 50015,'TABLE_ALREADY_OPEN',1;
                -- Lock only old orders for this table, outside the range used by current orders.
                IF EXISTS(SELECT 1 FROM dbo.bills o WITH(HOLDLOCK,INDEX(IX_Orders_LegacyTable))
                    LEFT JOIN dbo.Invoices i ON i.order_id=o.id
                    WHERE o.table_id=@table AND o.table_id IS NOT NULL AND o.session_id IS NULL AND o.status<>'cancelled'
                        AND (o.status<>'served' OR i.id IS NULL))
                    THROW 50017,'LEGACY_TABLE_ORDERS_UNFINISHED',1;
                INSERT dbo.TableSessions(table_id,request_id,opened_by) VALUES(@table,@request,@manager);
                UPDATE dbo.CafeTables SET token=NEWID() WHERE id=@table;
            END;
        END
        ELSE IF @action='close'
        BEGIN
            IF NOT EXISTS(SELECT 1 FROM dbo.TableSessions WHERE id=@session AND table_id=@table)
                THROW 50014,'SESSION_NOT_FOUND',1;
            IF EXISTS(SELECT 1 FROM dbo.TableSessions WHERE id=@session AND closed_at IS NULL)
            BEGIN
                IF @session<>@current OR @current IS NULL THROW 50015,'SESSION_CHANGED',1;
                IF EXISTS(SELECT 1 FROM dbo.bills o WITH(HOLDLOCK) LEFT JOIN dbo.Invoices i WITH(HOLDLOCK) ON i.order_id=o.id
                    WHERE o.session_id=@session AND o.status<>'cancelled' AND (o.status<>'served' OR i.id IS NULL))
                    THROW 50016,'SESSION_HAS_UNFINISHED_ORDERS',1;
                UPDATE dbo.TableSessions SET closed_by=@manager,closed_at=SYSUTCDATETIME() WHERE id=@session;
                UPDATE dbo.CafeTables SET token=NEWID() WHERE id=@table;
            END;
        END
        ELSE IF @action='rotate'
        BEGIN
            IF @session IS NULL OR @current IS NULL OR @session<>@current THROW 50014,'SESSION_NOT_OPEN',1;
            UPDATE dbo.CafeTables SET token=NEWID() WHERE id=@table;
        END
        ELSE THROW 50014,'INVALID_SESSION_ACTION',1;
        COMMIT;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
CREATE OR ALTER PROCEDURE dbo.SaveCafeTable @id INT,@manager INT,@name NVARCHAR(40),@active BIT
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        IF NOT EXISTS(SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@manager AND role='manager' AND active=1)
            THROW 50007,'TABLE_MANAGER_REQUIRED',1;
        IF @id=0 INSERT dbo.CafeTables(name,active) VALUES(@name,@active);
        ELSE
        BEGIN
            IF NOT EXISTS(SELECT 1 FROM dbo.CafeTables WITH(UPDLOCK,HOLDLOCK) WHERE id=@id)
                THROW 50008,'TABLE_NOT_FOUND',1;
            IF @active=0 AND EXISTS(SELECT 1 FROM dbo.TableSessions WHERE table_id=@id AND closed_at IS NULL)
                THROW 50016,'CLOSE_SESSION_BEFORE_DISABLING_TABLE',1;
            UPDATE dbo.CafeTables SET name=@name,active=@active WHERE id=@id;
        END;
        COMMIT;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
CREATE OR ALTER PROCEDURE dbo.SaveIngredient
    @id INT,@operator INT,@name NVARCHAR(100),@unit NVARCHAR(20)
AS
BEGIN
    SET NOCOUNT ON;
    SET XACT_ABORT ON;
    BEGIN TRY
        BEGIN TRAN;
        IF NOT EXISTS(SELECT 1 FROM dbo.users WITH(HOLDLOCK) WHERE id=@operator AND role='manager' AND active=1)
            THROW 50007,'INVALID_STOCK_OPERATOR',1;
        IF @id=0 INSERT dbo.Ingredients(name,unit) VALUES(@name,@unit);
        ELSE
        BEGIN
            DECLARE @previous NVARCHAR(20);
            SELECT @previous=unit FROM dbo.Ingredients WITH(UPDLOCK,HOLDLOCK) WHERE id=@id;
            IF @previous IS NULL THROW 50008,'INGREDIENT_NOT_FOUND',1;
            IF @previous COLLATE Latin1_General_100_BIN2 <> @unit COLLATE Latin1_General_100_BIN2
                AND EXISTS(SELECT 1 FROM dbo.StockMoves WHERE ingredient_id=@id)
                THROW 50012,'HISTORICAL_STOCK_UNIT_CONFLICT',1;
            UPDATE dbo.Ingredients SET name=@name,unit=@unit WHERE id=@id;
        END;
        COMMIT;
    END TRY
    BEGIN CATCH
        IF XACT_STATE()<>0 ROLLBACK;
        THROW;
    END CATCH
END;
GO
SET NOEXEC OFF;
GO
